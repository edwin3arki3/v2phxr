namespace ServiceLib.ViewModels;

/// <summary>v2pher: one server of the route Home shows: the only one, or a hop of a chain.</summary>
public sealed record HomeHop(string IndexId, string Name);

public enum EHomeState
{
    Off = 0,
    Connecting = 1,
    On = 2,
    Failed = 3,
    Disconnecting = 4,
}

/// <summary>
/// v2pher: the Home screen. One switch connects and disconnects; every connect runs four checks in order (core,
/// server, handshake, internet) and a failure names the check that failed, why, and what the core said.
/// The view reads the properties; it draws nothing of its own from the model's internals.
/// </summary>
public partial class HomeViewModel : MyReactiveObject
{
    /// <summary>Each check: 0 not run, 1 running, 2 passed, 3 failed, 4 skipped. One digit a check.</summary>
    [Reactive] public partial string StepStates { get; set; }

    [Reactive] public partial EHomeState State { get; set; }
    [Reactive] public partial string StatusWord { get; set; }
    [Reactive] public partial string Line1 { get; set; }
    [Reactive] public partial string Line2 { get; set; }
    [Reactive] public partial string Sub { get; set; }
    [Reactive] public partial string StepLine { get; set; }
    [Reactive] public partial string CountryCode { get; set; }
    [Reactive] public partial string YouCountryCode { get; set; }
    [Reactive] public partial string IpLabel { get; set; }
    [Reactive] public partial string Ip { get; set; }
    [Reactive] public partial string Location { get; set; }
    [Reactive] public partial string Clock { get; set; }
    [Reactive] public partial string Down { get; set; }
    [Reactive] public partial string Up { get; set; }
    [Reactive] public partial string Delay { get; set; }
    [Reactive] public partial string DownTotal { get; set; }
    [Reactive] public partial string UpTotal { get; set; }

    /// <summary>The leak check: "Not running", "Checking", "No leaks", "Not checked", "IP leak" or "IPv6 leak".</summary>
    [Reactive] public partial string LeakText { get; set; }

    [Reactive] public partial bool LeakFound { get; set; }

    /// <summary>The route the switch connects through: one server, or the hops of a chain in the order traffic takes them.</summary>
    public IReadOnlyList<HomeHop> Hops { get; private set; } = [];

    /// <summary>Goes up whenever <see cref="Hops" /> changes.</summary>
    [Reactive] public partial int HopsVersion { get; set; }

    /// <summary>The route is a chain made here and not saved as a preset.</summary>
    [Reactive] public partial bool ChainUnsaved { get; set; }

    /// <summary>The route is a chain (two hops or more).</summary>
    [Reactive] public partial bool IsChain { get; set; }

    /// <summary>Set by the main window: reload the list of servers and the core after the route changed.</summary>
    public Func<Task>? ApplyRoute { get; set; }

    /// <summary>Set by the main window: reload the list of servers only.</summary>
    public Func<Task>? RefreshServerList { get; set; }

    /// <summary>
    /// Asks for the password of this computer's user, which macOS and Linux need to set up TUN, and keeps it for
    /// as long as the app runs. True when a password that works was given. Set by the window.
    /// </summary>
    public Func<Task<bool>>? AskSudoPassword { get; set; }

    /// <summary>
    /// Away from Windows the core is started through sudo when TUN is on. True when the password for that is there,
    /// asking for it if it is not.
    /// </summary>
    private async Task<bool> HaveTunPasswordAsync()
    {
        if (_demo || Utils.IsWindows() || !AppManager.Instance.LinuxSudoPwd.IsNullOrEmpty())
        {
            return true;
        }
        return AskSudoPassword != null && await AskSudoPassword();
    }

    /// <summary>An unsaved chain just connected and works: the screen asks whether to keep it as a preset.</summary>
    public event Action? ChainWorked;

    private bool _askSaveChain;
    private int _tickCount;

    // The hop that was just added and has not carried traffic yet. If it does not within a minute it is taken
    // out again, the route before it is used, and the user is told.
    private string? _pendingHopId;
    private string _pendingHopName = string.Empty;

    /// <summary>A hop just added carried no traffic, was removed, and the route before it is in use again: its id and name.</summary>
    public event Action<string, string>? HopFailed;

    /// <summary>The connect failed only because TUN needs administrator rights: the screen offers the restart.</summary>
    [Reactive] public partial bool FailNeedsAdmin { get; set; }
    [Reactive] public partial string LeakMessage { get; set; }
    [Reactive] public partial string FailTitle { get; set; }
    [Reactive] public partial string FailText { get; set; }
    [Reactive] public partial string FailLog { get; set; }
    [Reactive] public partial string ExcludedText { get; set; }
    [Reactive] public partial bool UseProxy { get; set; }
    [Reactive] public partial bool UseTun { get; set; }

    private const int Attempts = 3;
    private const string NoValue = "none";

    private static readonly Regex _ipInfo = new(@"\(([A-Za-z]{2})\)\s*(\S+)", RegexOptions.Compiled);
    private static readonly string[] _handshakeWords = ["handshake", "reality", "tls", "certificate", "x509", "authentication", "unauthorized", "invalid user", "bad request", "eof"];
    private static readonly string[] _problemWords = ["error", "failed", "fail ", "rejected", "refused", "timeout", "timed out", "invalid", "unreachable", "denied", "closed"];

    private readonly bool _demo;
    private readonly List<string> _log = [];
    private readonly object _logLock = new();
    private int _generation;
    private DateTime _since = DateTime.Now;
    private string _serverName = string.Empty;
    private string _countryName = string.Empty;
    private long _downBytes;
    private long _upBytes;

    // The leak check. The real address is the one sites see with nothing routed; it is learnt while disconnected.
    private string _realIp = string.Empty;
    private string _realIp6 = string.Empty;
    private string _realCountry = string.Empty;
    private bool _realLookupRunning;
    private bool _hasServer = true;

    // The server the screen is showing the connection of; when another is picked while connected, the screen follows
    private string _shownIndexId = string.Empty;
    private bool _leakRunning;
    private bool _fixing;
    private int _offSeconds;
    private DateTime _nextLeakCheck = DateTime.MaxValue;

    private static readonly string[] _sixApis =
    [
        "https://api6.ipify.org?format=json",
        "https://api-ipv6.ip.sb/geoip",
    ];

    private enum EVia
    {
        /// <summary>Through the core's local port: what the VPN's exit looks like.</summary>
        Tunnel,

        /// <summary>A plain connection that ignores the system proxy: what an app that knows no proxy does.</summary>
        Direct,

        /// <summary>Through the Windows system proxy, as a browser does.</summary>
        SystemProxy,
    }

    // Asked in turn, through the VPN, until one answers with the exit IP and its country.
    private static readonly string[] _exitApis =
    [
        // The first two answer over IPv4 only, so a server with both kinds of address shows its IPv4 one, the one
        // its config is written with
        "https://api-ipv4.ip.sb/geoip",
        "https://api.ipify.org?format=json",
        "https://api.ip.sb/geoip",
        "https://ipwho.is/",
        "https://ipinfo.io/json",
        "https://api.country.is/",
        "https://ifconfig.co/json",
    ];

    public HomeViewModel() : this(false)
    {
    }

    private HomeViewModel(bool demo)
    {
        _demo = demo;
        StepStates = "0000";
        CountryCode = string.Empty;
        YouCountryCode = string.Empty;
        FailTitle = FailText = FailLog = string.Empty;
        LeakMessage = string.Empty;
        LeakText = "Not running";
        Down = Up = "0 B/s";
        DownTotal = UpTotal = "0 B total";
        Delay = NoValue;
        Clock = "00:00:00";
        Ip = NoValue;
        Location = NoValue;
        IpLabel = "PUBLIC IP";
        ExcludedText = "No apps excluded";
        UseProxy = true;
        ShowOff();
        if (demo)
        {
            return;
        }

        _config = ConfigTextHandler.Config;
        _config.HomeItem ??= new();
        UseProxy = _config.HomeItem.UseSystemProxy;
        UseTun = _config.HomeItem.UseTun;
        try
        {
            YouCountryCode = System.Globalization.RegionInfo.CurrentRegion.TwoLetterISORegionName ?? string.Empty;
        }
        catch
        {
        }

        AppEvents.SendMsgViewRequested.AsObservable().Subscribe(Remember);
        AppEvents.DispatcherStatisticsRequested.AsObservable().Subscribe(speed =>
        {
            if (State == EHomeState.On)
            {
                _downBytes += Math.Max(0, speed.ProxyDown);
                _upBytes += Math.Max(0, speed.ProxyUp);
                Down = Amount(speed.ProxyDown) + "/s";
                Up = Amount(speed.ProxyUp) + "/s";
                DownTotal = Amount(_downBytes) + " total";
                UpTotal = Amount(_upBytes) + " total";
            }
        });

        RefreshExcluded();
        // An unsaved chain that is not the route in use is a leftover of an earlier session
        _ = RemoveUnsavedChainsAsync(_config.IndexId);
        if (!IsRouted() && !_config.HomeItem.ConnectOnStart)
        {
            _ = DissolveUnsavedChainAsync();
        }
        if (_config.HomeItem.ConnectOnStart)
        {
            _ = ConnectAfterRestartAsync();
        }
        else if (IsRouted())
        {
            // The app was closed while connected: the proxy or the tunnel is still on. Show that, then check it.
            _ = AdoptRunningAsync();
        }
    }

    /// <summary>A model in a fixed state with sample values, for previews and screenshots. Touches nothing outside itself.</summary>
    public static HomeViewModel CreateDemo(EHomeState state)
    {
        var vm = new HomeViewModel(true)
        {
            YouCountryCode = "TR",
            ExcludedText = "3 apps excluded",
            _serverName = "My server",
        };
        switch (state)
        {
            case EHomeState.Connecting:
                vm.State = EHomeState.Connecting;
                vm.StatusWord = "CONNECTING, ATTEMPT 1 OF 3";
                vm.Line1 = "Connecting to";
                vm.Line2 = "My server";
                vm.Sub = "Running the 4 checks.";
                vm.StepStates = "2210";
                vm.StepLine = "Step 3 of 4. Waiting for the handshake.";
                vm.Ip = vm.Location = "checking";
                break;

            case EHomeState.On:
                vm.SetCountry("CA");
                vm.State = EHomeState.On;
                vm.StatusWord = "CONNECTED";
                vm.Line1 = "Connected to";
                vm.Line2 = "Canada";
                vm.Sub = "My server";
                vm.StepStates = "2222";
                vm.StepLine = "All 4 checks passed. Delay 86 ms.";
                vm.IpLabel = "PUBLIC IP, VIA VPN";
                vm.Ip = "198.51.100.24";
                vm.Location = "Canada";
                vm.Clock = "00:42:17";
                vm.Down = "1.2 MB/s";
                vm.Up = "180 KB/s";
                vm.DownTotal = "2.9 GB total";
                vm.UpTotal = "412 MB total";
                vm.Delay = "86 ms";
                vm.LeakText = "No leaks";
                break;

            case EHomeState.Failed:
                vm.State = EHomeState.Failed;
                vm.StatusWord = "FAILED AFTER 3 ATTEMPTS";
                vm.Line1 = "Could not connect to";
                vm.Line2 = "My server";
                vm.Sub = "Stopped at the handshake. Nothing is going through the VPN.";
                vm.StepStates = "2230";
                vm.StepLine = "Step 3 of 4 failed: handshake.";
                vm.FailTitle = "The server rejected the handshake";
                vm.FailText = "The server was reached, but it did not accept this config. The key, ID or security settings in the config do not match the server.";
                vm.FailLog = "core: reality verification failed (sample line)";
                break;
        }
        return vm;
    }

    /// <summary>The connected sample as a chain of three, for previews and screenshots.</summary>
    public static HomeViewModel CreateDemoChain()
    {
        var vm = CreateDemo(EHomeState.On);
        vm.Hops = [new HomeHop("demo-1", "London"), new HomeHop("demo-2", "Frankfurt"), new HomeHop("demo-3", "Toronto")];
        vm.IsChain = true;
        vm.ChainUnsaved = true;
        vm.HopsVersion = 1;
        vm.Sub = "London \u2192 Frankfurt \u2192 Toronto";
        return vm;
    }

    /// <summary>The connected sample with a leak found, for previews and screenshots.</summary>
    public static HomeViewModel CreateDemoLeak()
    {
        var vm = CreateDemo(EHomeState.On);
        vm.LeakFound = true;
        vm.LeakText = "IP leak";
        vm.LeakMessage = "Traffic is leaving outside the tunnel: sites see your real IP 203.0.113.7.";
        vm.StatusWord = "CONNECTED, LEAK FOUND";
        vm.Sub = "The tunnel is up, but part of your traffic is going around it.";
        return vm;
    }

    public async Task ToggleAsync()
    {
        switch (State)
        {
            case EHomeState.Off:
            case EHomeState.Failed:
                await ConnectAsync();
                break;

            case EHomeState.On:
            case EHomeState.Connecting:
                await DisconnectAsync();
                break;
        }
    }

    /// <summary>On Windows the tunnel adapter can only be made by an administrator.</summary>
    public bool TunNeedsAdmin => !_demo && Utils.IsWindows() && !Utils.IsAdministrator();

    /// <summary>
    /// TUN was asked for without administrator rights: v2pher starts itself again as administrator, as v2rayN does,
    /// and when <paramref name="connectAfter" /> is set it connects by itself once it is back. Windows asks the user
    /// for the permission; if it is refused nothing changes, TUN stays unticked, and false is returned.
    /// </summary>
    public async Task<bool> RestartAsAdminForTunAsync(bool connectAfter)
    {
        if (_demo)
        {
            return false;
        }
        var proxyBefore = UseProxy;
        _config.HomeItem.UseTun = true;
        _config.HomeItem.UseSystemProxy = UseProxy;
        _config.HomeItem.ConnectOnStart = connectAfter;
        await ConfigTextHandler.SaveConfig();

        if (ProcUtils.RebootAsAdmin())
        {
            UseTun = true;
            await AppManager.Instance.AppExitAsync(true);
            return true;
        }

        // The permission was refused: back to how it was
        UseTun = false;
        UseProxy = proxyBefore;
        _config.HomeItem.UseTun = false;
        _config.HomeItem.ConnectOnStart = false;
        await ConfigTextHandler.SaveConfig();
        NoticeManager.Instance.Enqueue("TUN was not turned on: Windows did not give v2pher administrator rights.");
        return false;
    }

    /// <summary>From the "TUN needs administrator rights" failure: connect with the system proxy alone.</summary>
    public async Task ConnectWithoutTunAsync()
    {
        if (_demo)
        {
            return;
        }
        UseTun = false;
        UseProxy = true;
        _config.HomeItem.UseTun = false;
        _config.HomeItem.UseSystemProxy = true;
        await ConnectAsync();
    }

    /// <summary>After a restart as administrator for TUN: wait for the app to be ready, then connect, once.</summary>
    private async Task ConnectAfterRestartAsync()
    {
        _config.HomeItem.ConnectOnStart = false;
        await ConfigTextHandler.SaveConfig();
        await Task.Delay(4000);
        if (State == EHomeState.Off && !TunNeedsAdmin)
        {
            await ConnectAsync();
        }
    }

    /// <summary>
    /// Ticks or unticks TUN. While connected it takes effect at once: the core reloads with or without the tunnel.
    /// One of the two (system proxy, TUN) always stays ticked, since with neither nothing would go through the VPN.
    /// </summary>
    public async Task SetTunAsync(bool on)
    {
        if (_demo || (on && TunNeedsAdmin))
        {
            return;
        }
        if (!on && !UseProxy)
        {
            await SetProxyAsync(true);
        }
        if (on && State == EHomeState.On && !await HaveTunPasswordAsync())
        {
            // No password, no TUN: the tick goes back
            UseTun = true;
            UseTun = false;
            return;
        }
        UseTun = on;
        _config.HomeItem.UseTun = on;
        if (State == EHomeState.On)
        {
            var status = StatusBarViewModel.Instance;
            if (status.EnableTun != on)
            {
                status.EnableTun = on;
            }
            _nextLeakCheck = DateTime.Now.AddSeconds(6);
        }
        await ConfigTextHandler.SaveConfig();
    }

    /// <summary>Ticks or unticks the system proxy; while connected it is set or cleared at once.</summary>
    public async Task SetProxyAsync(bool on)
    {
        if (_demo || (!on && !UseTun))
        {
            return;
        }
        UseProxy = on;
        _config.HomeItem.UseSystemProxy = on;
        if (State == EHomeState.On)
        {
            var want = on ? (int)ESysProxyType.ForcedChange : (int)ESysProxyType.ForcedClear;
            var status = StatusBarViewModel.Instance;
            if (status.SystemProxySelected != want)
            {
                status.SystemProxySelected = want;
            }
            _nextLeakCheck = DateTime.Now.AddSeconds(4);
        }
        await ConfigTextHandler.SaveConfig();
    }

    public async Task RetryAsync()
    {
        await ConnectAsync();
    }

    /// <summary>Once a second: the clock, and whether something else (the tray, the old status bar) changed the routing.</summary>
    public void Tick()
    {
        if (_demo)
        {
            return;
        }
        RefreshExcluded();
        if (_tickCount++ % 2 == 0)
        {
            _ = RefreshHopsAsync();
        }
        if (State == EHomeState.On)
        {
            var span = DateTime.Now - _since;
            Clock = $"{(int)span.TotalHours:00}:{span.Minutes:00}:{span.Seconds:00}";
            StatisticsManager.Instance.AddConnectedSecond(_config.IndexId);
            if (_fixing)
            {
                return;
            }
            if (!IsRouted())
            {
                ShowOff();
            }
            else if (!_config.IndexId.IsNullOrEmpty() && _config.IndexId != _shownIndexId)
            {
                // Another server was picked while connected (a click on its card): the core has reloaded with it,
                // so this is a new connection to show and to check
                _ = AdoptRunningAsync();
            }
            else if (DateTime.Now >= _nextLeakCheck)
            {
                _nextLeakCheck = DateTime.Now.AddSeconds(60);
                _ = LeakCheckAsync(_generation);
            }
        }
        else if (State == EHomeState.Off && IsRouted())
        {
            _ = AdoptRunningAsync();
        }
        else if (State == EHomeState.Off)
        {
            if (_offSeconds % 4 == 0)
            {
                _ = ShowSelectedAsync();
            }
            // While disconnected, learn the real address: it is shown, and it is what the leak check looks for later.
            if (_offSeconds++ % 45 == 2 && _realIp.IsNullOrEmpty())
            {
                _ = LookupRealAsync();
            }
        }
    }

    public void RefreshExcluded()
    {
        if (_demo)
        {
            return;
        }
        var item = _config.ExcludedAppsItem;
        var count = item is { Enabled: true, Apps: not null } ? item.Apps.Count(a => a.Enabled) : 0;
        ExcludedText = count switch
        {
            0 => "No apps excluded",
            1 => "1 app excluded",
            _ => $"{count} apps excluded",
        };
    }

    private bool IsRouted()
    {
        return _config.SystemProxyItem.SysProxyType == ESysProxyType.ForcedChange || _config.TunModeItem.EnableTun;
    }

    private async Task AdoptRunningAsync()
    {
        var generation = ++_generation;
        var node = await ConfigTextHandler.GetDefaultServer();
        _serverName = node?.Remarks ?? string.Empty;
        _shownIndexId = node?.IndexId ?? string.Empty;
        SetCountry(null);
        Delay = NoValue;
        ResetLeak();
        _since = DateTime.Now;
        _downBytes = _upBytes = 0;
        _nextLeakCheck = DateTime.Now.AddSeconds(5);
        Ip = Location = "checking";
        ShowOn(null);
        await Task.Delay(3000);
        if (generation != _generation)
        {
            return;
        }
        var result = await StatusBarViewModel.Instance.TestServerAvailability();
        if (generation == _generation && result is { Time: > 0 })
        {
            ShowOn(result);
        }
        else if (generation == _generation && _pendingHopId != null)
        {
            // The hop just added has carried nothing yet. It gets a minute, tested every few seconds; a route
            // that still carries nothing then is not left looking connected.
            StatusWord = "CHECKING THE NEW HOP";
            StepLine = $"Waiting for traffic through {_pendingHopName}. It is removed again if none comes within a minute.";
            var until = DateTime.Now.AddSeconds(55);
            while (DateTime.Now < until)
            {
                await Task.Delay(6000);
                if (generation != _generation)
                {
                    return;
                }
                result = await StatusBarViewModel.Instance.TestServerAvailability();
                if (generation != _generation)
                {
                    return;
                }
                if (result is { Time: > 0 })
                {
                    StepLine = $"Connected. Delay {result.Time} ms.";
                    ShowOn(result);
                    break;
                }
            }
            if (result is not { Time: > 0 })
            {
                await RollBackHopAsync();
                return;
            }
        }
        if (generation == _generation && result is { Time: > 0 })
        {
            _pendingHopId = null;
        }
        if (generation == _generation)
        {
            _ = LookupExitAsync(generation);
        }
        if (generation == _generation && result is { Time: > 0 } && _askSaveChain && ChainUnsaved)
        {
            _askSaveChain = false;
            ChainWorked?.Invoke();
        }
    }

    #region The route: one server, or a chain made here

    private static string NameOf(ProfileItem profile)
    {
        return profile.Remarks.IsNullOrEmpty() ? (profile.Address ?? "Server") : profile.Remarks;
    }

    /// <summary>Reads the route from the settings: the server in use, or the hops of the chain in use.</summary>
    public async Task RefreshHopsAsync()
    {
        if (_demo)
        {
            return;
        }
        try
        {
            var node = await ConfigTextHandler.GetDefaultServer();
            List<HomeHop> hops = [];
            var unsaved = false;
            var chain = false;
            if (node?.ConfigType == EConfigType.ProxyChain)
            {
                var extra = node.GetProtocolExtra();
                var children = await ConfigDbQuery.GetProfileItemsOrderedByIndexIds(Utils.String2List(extra.ChildItems) ?? []);
                hops = children.Select(child => new HomeHop(child.IndexId, NameOf(child))).ToList();
                unsaved = extra.ChainUnsaved == true;
                chain = true;
            }
            else if (node != null)
            {
                hops = [new HomeHop(node.IndexId, NameOf(node))];
            }
            if (!hops.SequenceEqual(Hops) || unsaved != ChainUnsaved || chain != IsChain)
            {
                Hops = hops;
                ChainUnsaved = unsaved;
                IsChain = chain;
                HopsVersion++;
            }
        }
        catch (Exception ex)
        {
            Logging.SaveLog("HomeViewModel.RefreshHops", ex);
        }
    }

    /// <summary>
    /// Adds a server after the route's last hop and connects through the longer route at once. From one server this
    /// makes a chain of two, kept out of the list of servers until the user saves it; a chain gets one more hop.
    /// </summary>
    public async Task AddHopAsync(string? indexId)
    {
        if (_demo || indexId.IsNullOrEmpty())
        {
            return;
        }
        var added = await ConfigDbQuery.GetProfileItem(indexId);
        if (added == null || added.ConfigType == EConfigType.Custom)
        {
            return;
        }
        var node = await ConfigTextHandler.GetDefaultServer();
        if (node == null)
        {
            // Nothing in use yet: the server is simply the one to use
            await ConfigTextHandler.SetDefaultServerIndex(added.IndexId);
            await ApplyAsync();
            return;
        }

        ProfileItem chain;
        List<ProfileItem> hops;
        var isNew = node.ConfigType != EConfigType.ProxyChain;
        if (isNew)
        {
            chain = new ProfileItem { Subid = node.Subid, ConfigType = EConfigType.ProxyChain, IsSub = false };
            hops = [node];
        }
        else
        {
            chain = node;
            hops = await ConfigDbQuery.GetProfileItemsOrderedByIndexIds(Utils.String2List(node.GetProtocolExtra().ChildItems) ?? []);
        }
        if (added.IndexId == chain.IndexId)
        {
            NoticeManager.Instance.Enqueue("A chain cannot go through itself.");
            return;
        }
        hops.Add(added);
        if (!await WriteChainAsync(chain, hops, isNew || chain.GetProtocolExtra().ChainUnsaved == true))
        {
            return;
        }
        if (isNew)
        {
            await RemoveUnsavedChainsAsync(chain.IndexId);
            await ConfigTextHandler.SetDefaultServerIndex(chain.IndexId);
        }
        _askSaveChain = isNew || chain.GetProtocolExtra().ChainUnsaved == true;
        _pendingHopId = added.IndexId;
        _pendingHopName = NameOf(added);
        await ApplyAsync();
    }

    /// <summary>
    /// The hop just added does not work: it is taken out of the chain, the route before it is connected through
    /// again, and the screen is told so that it can ask the user what to do.
    /// </summary>
    private async Task RollBackHopAsync()
    {
        var id = _pendingHopId;
        var name = _pendingHopName;
        _pendingHopId = null;
        if (id == null)
        {
            return;
        }
        var node = await ConfigTextHandler.GetDefaultServer();
        if (node?.ConfigType == EConfigType.ProxyChain)
        {
            var ids = Utils.String2List(node.GetProtocolExtra().ChildItems) ?? [];
            var index = ids.LastIndexOf(id);
            if (index >= 0)
            {
                await RemoveHopAsync(index);
            }
        }
        HopFailed?.Invoke(id, name);
    }

    /// <summary>
    /// Takes a hop out of the chain and connects without it at once. A chain left with one hop is that server again;
    /// if it was an unsaved chain it is gone, and a saved preset stays as it was.
    /// </summary>
    public async Task RemoveHopAsync(int index)
    {
        if (_demo)
        {
            return;
        }
        var node = await ConfigTextHandler.GetDefaultServer();
        if (node?.ConfigType != EConfigType.ProxyChain)
        {
            return;
        }
        var extra = node.GetProtocolExtra();
        var hops = await ConfigDbQuery.GetProfileItemsOrderedByIndexIds(Utils.String2List(extra.ChildItems) ?? []);
        if (index < 0 || index >= hops.Count)
        {
            return;
        }
        hops.RemoveAt(index);
        var unsaved = extra.ChainUnsaved == true;
        if (hops.Count <= 1)
        {
            if (hops.Count == 1)
            {
                await ConfigTextHandler.SetDefaultServerIndex(hops[0].IndexId);
            }
            if (unsaved)
            {
                await ConfigDbHandler.RemoveServers([node]);
            }
        }
        else if (!await WriteChainAsync(node, hops, unsaved))
        {
            return;
        }
        _askSaveChain = false;
        _pendingHopId = null;
        await ApplyAsync();
    }

    /// <summary>Keeps the chain in use as a preset: from now on it is one of the user's servers.</summary>
    public async Task SaveChainAsync()
    {
        if (_demo)
        {
            return;
        }
        var node = await ConfigTextHandler.GetDefaultServer();
        if (node?.ConfigType != EConfigType.ProxyChain)
        {
            return;
        }
        node.SetProtocolExtra(node.GetProtocolExtra() with { ChainUnsaved = null });
        if (await ConfigDbHandler.AddServerCommon(node) == 0)
        {
            _askSaveChain = false;
            NoticeManager.Instance.Enqueue($"Saved as a preset: {node.Remarks}. It is on the Servers page, where it can be renamed.");
            await RefreshHopsAsync();
            if (RefreshServerList != null)
            {
                await RefreshServerList();
            }
        }
    }

    /// <summary>Stores the hops in the chain profile, with the core that can run them. False when no core can.</summary>
    private static async Task<bool> WriteChainAsync(ProfileItem chain, List<ProfileItem> hops, bool unsaved)
    {
        var (core, note) = ChainBuilderViewModel.PickCoreFor(hops);
        if (core == null)
        {
            NoticeManager.Instance.Enqueue(note);
            return false;
        }
        var extra = chain.GetProtocolExtra() with
        {
            ChildItems = Utils.List2String(hops.Select(h => h.IndexId).ToList()),
            SubChildItems = null,
            Filter = null,
            ChainUnsaved = unsaved ? true : null,
        };
        var problem = AetherMembers.SaveProblem(EConfigType.ProxyChain, core.Value, await AetherMembers.EditorMembersAsync(hops, extra));
        if (problem != null)
        {
            NoticeManager.Instance.Enqueue(problem);
            return false;
        }
        chain.ConfigType = EConfigType.ProxyChain;
        chain.CoreType = core;
        if (unsaved || chain.Remarks.IsNullOrEmpty())
        {
            // An unsaved chain is named after its hops, so that it reads right wherever it is shown
            chain.Remarks = string.Join(" \u2192 ", hops.Select(NameOf));
        }
        chain.SetProtocolExtra(extra);
        return await ConfigDbHandler.AddServerCommon(chain) == 0;
    }

    /// <summary>There is one unsaved chain at most: the one in use. Any other is a leftover and is removed.</summary>
    private async Task RemoveUnsavedChainsAsync(string? keep)
    {
        try
        {
            var all = await ConfigDbQuery.ProfileItems(string.Empty) ?? [];
            var leftovers = all
                .Where(p => p.ConfigType == EConfigType.ProxyChain && p.IndexId != keep && p.GetProtocolExtra().ChainUnsaved == true)
                .ToList();
            if (leftovers.Count > 0)
            {
                await ConfigDbHandler.RemoveServers(leftovers);
            }
        }
        catch (Exception ex)
        {
            Logging.SaveLog("HomeViewModel.RemoveUnsavedChains", ex);
        }
    }

    /// <summary>After the route changed: the core reloads with it, and the switch follows: connected stays connected.</summary>
    private async Task ApplyAsync()
    {
        if (ApplyRoute != null)
        {
            await ApplyRoute();
        }
        await RefreshHopsAsync();
        if (State == EHomeState.On)
        {
            // The same or another profile, but a different route: show it and check it as a new connection
            _ = AdoptRunningAsync();
        }
        else if (State is EHomeState.Off or EHomeState.Failed)
        {
            await ConnectAsync();
            if (State == EHomeState.Failed && _pendingHopId != null)
            {
                await RollBackHopAsync();
            }
            else if (State == EHomeState.On)
            {
                _pendingHopId = null;
            }
        }
    }

    #endregion The route: one server, or a chain made here

    /// <summary>
    /// The exit IP and its country, asked through the VPN. The availability test asks one service; when that one is
    /// blocked or slow the Home screen would show nothing, so this asks several in turn and tries again for a while.
    /// </summary>
    private async Task LookupExitAsync(int generation)
    {
        // Nothing to look up when the country is known and the address is an IPv4 one. An IPv6 address from the first
        // test is kept unless an IPv4 one is found.
        if (!CountryCode.IsNullOrEmpty() && Ip != "checking" && Ip != NoValue && !Ip.Contains(':'))
        {
            return;
        }
        for (var round = 0; round < 4; round++)
        {
            foreach (var url in _exitApis)
            {
                if (generation != _generation || State != EHomeState.On)
                {
                    return;
                }
                var exit = await AskExitAsync(url);
                if (generation != _generation || State != EHomeState.On)
                {
                    return;
                }
                if (exit == null)
                {
                    continue;
                }
                var four = !exit.Value.Ip.IsNullOrEmpty() && !exit.Value.Ip.Contains(':');
                if (four || (!exit.Value.Ip.IsNullOrEmpty() && (Ip == "checking" || Ip == NoValue)))
                {
                    Ip = exit.Value.Ip;
                }
                if (!exit.Value.Country.IsNullOrEmpty() && CountryCode.IsNullOrEmpty())
                {
                    SetCountry(exit.Value.Country);
                    ShowOn(null);
                }
                if (!CountryCode.IsNullOrEmpty() && !Ip.Contains(':') && Ip != "checking")
                {
                    return;
                }
            }
            if (!CountryCode.IsNullOrEmpty() && Ip != "checking")
            {
                // The country and an address are known; the server simply has no IPv4 exit
                return;
            }
            await Task.Delay(3000);
        }
        if (generation == _generation && State == EHomeState.On)
        {
            if (Ip == "checking")
            {
                Ip = "not found";
            }
            if (Location == "checking")
            {
                Location = "not found";
            }
        }
    }

    private readonly record struct Exit(string Ip, string Country);

    private static async Task<Exit?> AskExitAsync(string url, EVia via = EVia.Tunnel)
    {
        try
        {
            using var handler = new System.Net.Http.SocketsHttpHandler { ConnectTimeout = TimeSpan.FromSeconds(6) };
            switch (via)
            {
                case EVia.Tunnel:
                    var port = AppManager.Instance.GetLocalPort(EInboundProtocol.socks);
                    handler.Proxy = new System.Net.WebProxy($"socks5://{Global.Loopback}:{port}");
                    handler.UseProxy = true;
                    break;

                case EVia.Direct:
                    handler.UseProxy = false;
                    break;

                default:
                    if (Utils.IsMacOS())
                    {
                        // As an app that follows the system's proxy settings would connect right now
                        var (_, proxy) = await MacSystemProxyAsync();
                        handler.UseProxy = proxy != null;
                        if (proxy != null)
                        {
                            handler.Proxy = new System.Net.WebProxy(proxy);
                        }
                    }
                    else
                    {
                        handler.Proxy = System.Net.Http.HttpClient.DefaultProxy;
                        handler.UseProxy = true;
                    }
                    break;
            }
            using var client = new System.Net.Http.HttpClient(handler) { Timeout = TimeSpan.FromSeconds(8) };
            client.DefaultRequestHeaders.UserAgent.ParseAdd("Mozilla/5.0");
            var text = await client.GetStringAsync(url);
            using var document = System.Text.Json.JsonDocument.Parse(text);
            var root = document.RootElement;
            if (root.ValueKind != System.Text.Json.JsonValueKind.Object)
            {
                return null;
            }

            string Read(params string[] names)
            {
                foreach (var name in names)
                {
                    if (root.TryGetProperty(name, out var value) && value.ValueKind == System.Text.Json.JsonValueKind.String)
                    {
                        return value.GetString() ?? string.Empty;
                    }
                }
                return string.Empty;
            }

            var ip = Read("ip", "query", "ip_addr", "clientIp");
            var country = Read("country_code", "countryCode", "country_iso", "country");
            if (country.Length != 2)
            {
                country = string.Empty;
            }
            return ip.IsNullOrEmpty() && country.IsNullOrEmpty() ? null : new Exit(ip, country.ToUpperInvariant());
        }
        catch
        {
            return null;
        }
    }

    /// <summary>The first address any of the services reports, asked the given way; null when none answers.</summary>
    /// <summary>
    /// The proxy macOS sends web traffic through at this moment, read from the system itself (scutil --proxy):
    /// null when there is none. Known is false when it cannot be told: the settings could not be read, or they
    /// point at a script (PAC) that only a browser can follow.
    /// </summary>
    private static async Task<(bool Known, string? Proxy)> MacSystemProxyAsync()
    {
        try
        {
            using var process = new System.Diagnostics.Process();
            process.StartInfo = new System.Diagnostics.ProcessStartInfo("/usr/sbin/scutil", "--proxy")
            {
                RedirectStandardOutput = true,
                UseShellExecute = false,
                CreateNoWindow = true,
            };
            process.Start();
            var reading = process.StandardOutput.ReadToEndAsync();
            if (await Task.WhenAny(reading, Task.Delay(4000)) != reading)
            {
                try
                {
                    process.Kill();
                }
                catch
                {
                    // Gone already
                }
                return (false, null);
            }

            var found = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
            foreach (var line in (await reading).Split('\n'))
            {
                var colon = line.IndexOf(':');
                if (colon > 0)
                {
                    found[line[..colon].Trim()] = line[(colon + 1)..].Trim();
                }
            }
            bool On(string name) => found.TryGetValue(name, out var value) && value == "1";
            string? At(string kind, string scheme)
            {
                return On($"{kind}Enable") && found.TryGetValue($"{kind}Proxy", out var host) && !host.IsNullOrEmpty()
                    && found.TryGetValue($"{kind}Port", out var port) && int.TryParse(port, out var number)
                    ? $"{scheme}://{host}:{number}"
                    : null;
            }

            var proxy = At("HTTPS", "http") ?? At("HTTP", "http") ?? At("SOCKS", "socks5");
            if (proxy == null && On("ProxyAutoConfigEnable"))
            {
                return (false, null);
            }
            return (true, proxy);
        }
        catch (Exception ex)
        {
            Logging.SaveLog("Mac system proxy", ex);
            return (false, null);
        }
    }

    private static async Task<Exit?> FirstAnswerAsync(string[] urls, EVia via)
    {
        foreach (var url in urls)
        {
            var answer = await AskExitAsync(url, via);
            if (answer != null && !answer.Value.Ip.IsNullOrEmpty())
            {
                return answer;
            }
        }
        return null;
    }

    /// <summary>The address and country sites see with nothing routed. Only an answer that arrives while still disconnected counts.</summary>
    private async Task LookupRealAsync()
    {
        if (_demo || _realLookupRunning)
        {
            return;
        }
        _realLookupRunning = true;
        try
        {
            var generation = _generation;
            var answer = await FirstAnswerAsync(_exitApis, EVia.Direct);
            if (answer == null || generation != _generation || State != EHomeState.Off || IsRouted())
            {
                return;
            }
            _realIp = answer.Value.Ip;
            if (!answer.Value.Country.IsNullOrEmpty())
            {
                _realCountry = answer.Value.Country;
                YouCountryCode = _realCountry;
            }
            ShowReal();

            var six = await FirstAnswerAsync(_sixApis, EVia.Direct);
            if (six != null && generation == _generation && State == EHomeState.Off && !IsRouted() && six.Value.Ip.Contains(':'))
            {
                _realIp6 = six.Value.Ip;
            }
        }
        finally
        {
            _realLookupRunning = false;
        }
    }

    /// <summary>While disconnected: which server the switch will connect to, or that there is none yet.</summary>
    private async Task ShowSelectedAsync()
    {
        var node = await ConfigTextHandler.GetDefaultServer();
        if (State != EHomeState.Off)
        {
            return;
        }
        _serverName = node == null ? string.Empty : (node.Remarks.IsNullOrEmpty() ? node.Address : node.Remarks);
        _hasServer = node != null;
        Sub = OffSub();
    }

    /// <summary>The line under "Unprotected": what sites see now, and what the switch will connect to.</summary>
    private string OffSub()
    {
        var country = CountryCatalog.Find(_realCountry)?.Name;
        var seen = _realIp.IsNullOrEmpty()
            ? "Sites can see your real IP."
            : (country == null ? $"Sites see your real IP, {_realIp}." : $"Sites see your real IP, {_realIp}, in {country}.");
        if (!_hasServer)
        {
            return $"{seen} No server yet: open Servers and add one.";
        }
        return _serverName.IsNullOrEmpty() ? seen : $"{seen} Selected server: {_serverName}.";
    }

    private void ShowReal()
    {
        if (State != EHomeState.Off || _realIp.IsNullOrEmpty())
        {
            return;
        }
        IpLabel = "PUBLIC IP, REAL";
        Ip = _realIp;
        Location = CountryCatalog.Find(_realCountry)?.Name ?? "Your ISP";
        Sub = OffSub();
    }

    private void ResetLeak()
    {
        LeakFound = false;
        LeakMessage = string.Empty;
        LeakText = "Not running";
        _nextLeakCheck = DateTime.MaxValue;
    }

    /// <summary>
    /// Looks for traffic going around the VPN, as soon as the connection is up and every minute after.
    ///
    /// The same service is asked twice at the same moment: once through the core's own port, which is the VPN for
    /// certain, and once the way under test: a plain connection when TUN is on (it must be caught by the tunnel), or a
    /// connection that follows the system proxy when only the proxy is on. Both answers should name the same address,
    /// or at least the same country (a server can leave through several addresses). A different address in a
    /// different country means that path goes around the VPN. Nothing has to be known beforehand, so the check does
    /// not depend on having seen the real address while disconnected.
    ///
    /// With TUN on the same is asked over IPv6 when the real IPv6 address is known: a tunnel that carries no IPv6
    /// leaves it open.
    /// </summary>
    private async Task LeakCheckAsync(int generation)
    {
        if (_demo || _leakRunning || State != EHomeState.On)
        {
            return;
        }
        _leakRunning = true;
        try
        {
            bool Stale() => generation != _generation || State != EHomeState.On;

            if (!LeakFound)
            {
                LeakText = "Checking";
            }
            var tun = _config.TunModeItem.EnableTun;
            if (!tun && Utils.IsLinux())
            {
                // Without TUN the question is whether a connection that follows the system proxy leaves through the
                // VPN. On Windows and macOS the app can make such a connection itself; on Linux there is no one
                // place the system proxy is kept, so there is nothing to ask.
                SetLeak(null, "TUN only");
                return;
            }
            if (!tun && Utils.IsMacOS() && !(await MacSystemProxyAsync()).Known)
            {
                SetLeak(null, "Not checked");
                return;
            }
            var way = tun ? EVia.Direct : EVia.SystemProxy;

            Exit? through = null;
            Exit? seen = null;
            foreach (var url in _exitApis)
            {
                var first = AskExitAsync(url, EVia.Tunnel);
                var second = AskExitAsync(url, way);
                await Task.WhenAll(first, second);
                if (Stale())
                {
                    return;
                }
                if (first.Result is { } a && second.Result is { } b && !a.Ip.IsNullOrEmpty() && !b.Ip.IsNullOrEmpty())
                {
                    through = a;
                    seen = b;
                    break;
                }
                if (first.Result != null && second.Result == null && !_realIp.IsNullOrEmpty())
                {
                    // The VPN answers and the other path does not: no verdict from this service, try the next
                    continue;
                }
            }
            if (through == null || seen == null)
            {
                if (!LeakFound)
                {
                    LeakText = "No answer";
                }
                return;
            }

            var sameAddress = seen.Value.Ip == through.Value.Ip;
            var sameCountry = !seen.Value.Country.IsNullOrEmpty() && seen.Value.Country == through.Value.Country;
            var isReal = !_realIp.IsNullOrEmpty() && seen.Value.Ip == _realIp && _realIp != through.Value.Ip;
            if (isReal || (!sameAddress && !sameCountry))
            {
                var where = CountryCatalog.Find(seen.Value.Country)?.Name;
                var shown = where == null ? seen.Value.Ip : $"{seen.Value.Ip} ({where})";
                SetLeak(tun
                    ? $"Traffic is leaving outside the tunnel: sites see {shown} instead of the VPN's address."
                    : $"The system proxy is not in use: apps that follow it reach sites as {shown} instead of the VPN's address.", "IP leak");
                return;
            }

            if (tun && !_realIp6.IsNullOrEmpty())
            {
                var six = await FirstAnswerAsync(_sixApis, EVia.Direct);
                if (Stale())
                {
                    return;
                }
                if (six != null && six.Value.Ip == _realIp6)
                {
                    SetLeak("IPv6 traffic is leaving outside the tunnel: sites see your real IPv6 address.", "IPv6 leak");
                    return;
                }
            }
            SetLeak(null, "No leaks");
        }
        finally
        {
            _leakRunning = false;
        }
    }

    private void SetLeak(string? message, string text)
    {
        LeakMessage = message ?? string.Empty;
        LeakText = text;
        LeakFound = message != null;
        if (State == EHomeState.On)
        {
            StatusWord = LeakFound ? "CONNECTED, LEAK FOUND" : "CONNECTED";
            Sub = LeakFound ? "The tunnel is up, but part of your traffic is going around it." : _serverName;
        }
    }

    /// <summary>Puts the routing back the way the switch set it (the system proxy again, or the core reloaded), then checks again.</summary>
    public async Task FixLeakAsync()
    {
        if (_demo || State != EHomeState.On || _fixing)
        {
            return;
        }
        _fixing = true;
        try
        {
            LeakText = "Checking";
            var status = StatusBarViewModel.Instance;
            if (_config.TunModeItem.EnableTun)
            {
                status.ReloadRequested.Publish();
            }
            else
            {
                status.SystemProxySelected = (int)ESysProxyType.ForcedClear;
                await Task.Delay(500);
                status.SystemProxySelected = (int)ESysProxyType.ForcedChange;
            }
            await Task.Delay(3000);
        }
        finally
        {
            _fixing = false;
        }
        await LeakCheckAsync(_generation);
    }

    public async Task CheckLeakAgainAsync()
    {
        await LeakCheckAsync(_generation);
    }

    private static string Amount(long bytes)
    {
        return bytes <= 0 ? "0 B" : Utils.HumanFy(bytes);
    }

    private async Task ConnectAsync()
    {
        var generation = ++_generation;
        FailTitle = FailText = FailLog = string.Empty;
        FailNeedsAdmin = false;
        ResetLeak();

        if (!_demo && !AccountManager.Instance.Allowed)
        {
            Fail(0, "Sign in first", "v2pher connects only while you are signed in with an approved account.", string.Empty);
            return;
        }

        var node = await ConfigTextHandler.GetDefaultServer();
        if (node == null)
        {
            _serverName = string.Empty;
            Fail(0, "No server is selected", "Open Servers, add a config (paste a link, scan a code or fill in the form), select it, then connect.", string.Empty);
            return;
        }
        _serverName = node.Remarks.IsNullOrEmpty() ? node.Address : node.Remarks;
        _shownIndexId = node.IndexId ?? string.Empty;

        if (!UseProxy && !UseTun)
        {
            UseProxy = true;
        }
        if (UseTun && Utils.IsWindows() && !Utils.IsAdministrator())
        {
            // As v2rayN does: restart as administrator without asking, and connect once back
            if (await RestartAsAdminForTunAsync(true))
            {
                return;
            }
            UseTun = true;
            Fail(0, "TUN mode needs administrator rights", "TUN sends all of this computer's traffic through the VPN, and Windows only lets an administrator set that up. The permission was not given. Restart v2pher as administrator to connect with TUN on, or connect now without TUN.", string.Empty);
            FailNeedsAdmin = true;
            return;
        }
        if (UseTun && !await HaveTunPasswordAsync())
        {
            var computer = Utils.IsMacOS() ? "Mac" : "computer";
            Fail(0, $"TUN mode needs your {computer}'s password", $"TUN sends all of this {computer}'s traffic through the VPN, and only an administrator may set that up. Press the switch again and type the password you log in to this {computer} with, or untick TUN to connect with the system proxy.", string.Empty);
            return;
        }
        _config.HomeItem.UseSystemProxy = UseProxy;
        _config.HomeItem.UseTun = UseTun;

        for (var attempt = 1; attempt <= Attempts; attempt++)
        {
            SetCountry(null);
            State = EHomeState.Connecting;
            StatusWord = $"CONNECTING, ATTEMPT {attempt} OF {Attempts}";
            Line1 = "Connecting to";
            Line2 = _serverName;
            Sub = "Running the 4 checks.";
            Ip = Location = "checking";
            IpLabel = "PUBLIC IP";
            Delay = NoValue;
            ClearLog();

            // 1. Core
            Step("1000", "Step 1 of 4. Starting the core and loading the config.");
            var status = StatusBarViewModel.Instance;
            var wantProxy = UseProxy ? (int)ESysProxyType.ForcedChange : (int)ESysProxyType.ForcedClear;
            if (status.SystemProxySelected != wantProxy)
            {
                status.SystemProxySelected = wantProxy;
            }
            if (status.EnableTun != UseTun)
            {
                status.EnableTun = UseTun;
                await Task.Delay(2500);
            }
            if (!await WaitForCoreAsync(generation))
            {
                if (generation != _generation)
                {
                    return;
                }
                Fail(0, "The core did not start", "The local proxy port is not open, so the core is not running. The config may be invalid for this core, or the core file is missing.", ProblemLines());
                return;
            }
            if (generation != _generation)
            {
                return;
            }

            // 2. Server
            Step("2100", "Step 2 of 4. Reaching the server.");
            var reach = await ReachServerAsync(node);
            if (generation != _generation)
            {
                return;
            }
            if (reach.Failure != null)
            {
                Fail(1, reach.Failure.Value.Title, reach.Failure.Value.Text, string.Empty);
                return;
            }
            var second = reach.Skipped ? '4' : '2';

            // 3 and 4. Handshake, then traffic out
            Step($"2{second}10", "Step 3 of 4. Waiting for the handshake.");
            var result = await status.TestServerAvailability();
            if (generation != _generation)
            {
                return;
            }
            if (result is { Time: > 0 })
            {
                _since = DateTime.Now;
                _downBytes = _upBytes = 0;
                _nextLeakCheck = DateTime.Now.AddSeconds(60);
                Step($"2{second}22", $"All checks passed. Delay {result.Time} ms.");
                ShowOn(result);
                _ = LookupExitAsync(generation);
                // The leak check starts with the connection, not some seconds after it
                LeakText = "Checking";
                _ = LeakCheckAsync(generation);
                await ConfigTextHandler.SaveConfig();
                return;
            }

            var lines = ProblemLines();
            var handshake = LooksLikeHandshake(lines);
            if (attempt < Attempts)
            {
                StatusWord = $"RETRYING, ATTEMPT {attempt + 1} OF {Attempts} NEXT";
                Step(handshake ? $"2{second}30" : $"2{second}23", handshake ? "Step 3 of 4 failed: handshake. Retrying." : "Step 4 of 4 failed: no traffic came back. Retrying.");
                await Task.Delay(1500);
                if (generation != _generation)
                {
                    return;
                }
                continue;
            }

            if (handshake)
            {
                Fail(2, "The server rejected the handshake", $"The server was reached, but it did not accept this config {Attempts} times. The key, ID, SNI or security settings in the config do not match the server.", lines, second);
            }
            else
            {
                Fail(3, "No traffic came back through the tunnel", $"The core started and the server was reached, but a test request through the VPN got no answer {Attempts} times. The server may be blocked on this network, overloaded, or its own internet access is down.", lines, second);
            }
        }
    }

    private async Task DisconnectAsync()
    {
        ++_generation;
        State = EHomeState.Disconnecting;
        StatusWord = "DISCONNECTING";
        Line1 = "Disconnecting from";
        Sub = "Closing the tunnel and restoring your network settings.";
        var status = StatusBarViewModel.Instance;
        if (status.SystemProxySelected != (int)ESysProxyType.ForcedClear)
        {
            status.SystemProxySelected = (int)ESysProxyType.ForcedClear;
        }
        if (status.EnableTun)
        {
            status.EnableTun = false;
        }
        await Task.Delay(800);
        await DissolveUnsavedChainAsync();
        ShowOff();
    }

    /// <summary>
    /// A chain made on Home and not saved lasts as long as its connection. Once disconnected it is gone, and the
    /// server in use is the one it started from, its first hop; to have the chain again it is put together again,
    /// or saved as a preset while it is connected.
    /// </summary>
    private async Task DissolveUnsavedChainAsync()
    {
        try
        {
            var node = await ConfigTextHandler.GetDefaultServer();
            if (node?.ConfigType != EConfigType.ProxyChain || node.GetProtocolExtra().ChainUnsaved != true)
            {
                return;
            }
            var first = (Utils.String2List(node.GetProtocolExtra().ChildItems) ?? []).FirstOrDefault(id => !id.IsNullOrEmpty());
            if (!first.IsNullOrEmpty())
            {
                await ConfigTextHandler.SetDefaultServerIndex(first);
            }
            await ConfigDbHandler.RemoveServers([node]);
            _pendingHopId = null;
            _askSaveChain = false;
            _shownIndexId = first ?? string.Empty;
            if (RefreshServerList != null)
            {
                await RefreshServerList();
            }
            await RefreshHopsAsync();
        }
        catch (Exception ex)
        {
            Logging.SaveLog("HomeViewModel.DissolveUnsavedChain", ex);
        }
    }

    private void ShowOff()
    {
        State = EHomeState.Off;
        StatusWord = "NOT CONNECTED";
        Line1 = "Your connection is";
        Line2 = "Unprotected";
        Sub = _serverName.IsNullOrEmpty() ? "Sites can see your real IP." : $"Sites can see your real IP. Selected server: {_serverName}.";
        StepStates = "0000";
        StepLine = "4 checks run on every connect.";
        SetCountry(null);
        IpLabel = "PUBLIC IP";
        Ip = NoValue;
        Location = NoValue;
        Clock = "00:00:00";
        Down = Up = "0 B/s";
        DownTotal = UpTotal = "0 B total";
        Delay = NoValue;
        ResetLeak();
        _offSeconds = 0;
        ShowReal();
    }

    private void ShowOn(AvailabilityCheckResult? result)
    {
        if (result != null)
        {
            Delay = $"{result.Time} ms";
            var match = _ipInfo.Match(result.GetValidIp() ?? string.Empty);
            if (match.Success)
            {
                SetCountry(match.Groups[1].Value);
                Ip = match.Groups[2].Value;
            }
            else if (!result.GetValidIp().IsNullOrEmpty())
            {
                Ip = result.GetValidIp();
            }
        }
        IpLabel = "PUBLIC IP, VIA VPN";
        // Until the lookup answers, say that it is being looked up rather than that there is none.
        Location = _countryName.IsNullOrEmpty() ? (Location == "not found" ? Location : "checking") : _countryName;
        if (Ip == NoValue)
        {
            Ip = "checking";
        }
        Line1 = "Connected to";
        Line2 = _countryName.IsNullOrEmpty() ? (_serverName.IsNullOrEmpty() ? "your server" : _serverName) : _countryName;
        Sub = LeakFound ? "The tunnel is up, but part of your traffic is going around it." : _serverName;
        StatusWord = LeakFound ? "CONNECTED, LEAK FOUND" : "CONNECTED";
        if (StepStates == "0000")
        {
            StepStates = "2222";
            StepLine = "Connected.";
        }
        State = EHomeState.On;
    }

    private void Fail(int step, string title, string text, string log, char second = '2')
    {
        var states = new[] { '2', second, '2', '2' };
        for (var i = step; i < 4; i++)
        {
            states[i] = i == step ? '3' : '0';
        }
        StepStates = new string(states);
        string[] names = ["core", "server", "handshake", "internet"];
        StepLine = $"Step {step + 1} of 4 failed: {names[step]}.";
        FailTitle = title;
        FailText = text;
        FailLog = log;
        StatusWord = "FAILED";
        Line1 = "Could not connect to";
        Line2 = _serverName.IsNullOrEmpty() ? "a server" : _serverName;
        Sub = "Nothing is going through the VPN.";
        Ip = Location = NoValue;
        ResetLeak();
        State = EHomeState.Failed;
    }

    private void Step(string states, string line)
    {
        StepStates = states;
        StepLine = line;
    }

    private void SetCountry(string? code)
    {
        var info = CountryCatalog.Find(code);
        _countryName = info?.Name ?? string.Empty;
        CountryCode = info?.Code ?? string.Empty;
        if (!_demo && !_countryName.IsNullOrEmpty())
        {
            AccountManager.Instance.NoteLocation(_shownIndexId, _countryName);
        }
    }

    /// <summary>Disconnects if connected or connecting: the account stopped being usable.</summary>
    public async Task DisconnectIfOnAsync()
    {
        if (State is EHomeState.On or EHomeState.Connecting)
        {
            await DisconnectAsync();
        }
    }

    /// <summary>The core is up when its local proxy port accepts a connection. Asks for one reload if it does not.</summary>
    private async Task<bool> WaitForCoreAsync(int generation)
    {
        var port = AppManager.Instance.GetLocalPort(EInboundProtocol.socks);
        for (var i = 0; i < 26; i++)
        {
            if (generation != _generation)
            {
                return false;
            }
            if (await CanConnectAsync(Global.Loopback, port, 500) == null)
            {
                return true;
            }
            if (i == 8)
            {
                StatusBarViewModel.Instance.ReloadRequested.Publish();
            }
            await Task.Delay(400);
        }
        return false;
    }

    private readonly record struct Failure(string Title, string Text);

    private readonly record struct Reach(bool Skipped, Failure? Failure);

    private static async Task<Reach> ReachServerAsync(ProfileItem node)
    {
        // Only protocols that open a TCP connection to one address can be checked this way.
        EConfigType[] tcp = [EConfigType.VMess, EConfigType.VLESS, EConfigType.Trojan, EConfigType.Shadowsocks, EConfigType.SOCKS, EConfigType.HTTP, EConfigType.Anytls, EConfigType.Naive, EConfigType.SSH];
        if (!tcp.Contains(node.ConfigType) || node.Address.IsNullOrEmpty() || node.Port <= 0)
        {
            return new Reach(true, null);
        }
        if (node.Address == Global.Loopback || node.Address == "localhost")
        {
            return new Reach(true, null);
        }
        var error = await CanConnectAsync(node.Address, node.Port, 5000);
        return error switch
        {
            null => new Reach(false, null),
            "dns" => new Reach(false, new Failure("The server name could not be found", $"\"{node.Address}\" did not resolve to an address. Check the address in the config, or your DNS.")),
            "refused" => new Reach(false, new Failure("The server refused the connection", $"{node.Address} answered, but nothing is listening on port {node.Port}. The port in the config is wrong, or the service on the server is stopped.")),
            _ => new Reach(false, new Failure("The server could not be reached", $"{node.Address}:{node.Port} did not answer within 5 seconds. The server may be down, the address or port wrong, or the server is blocked on this network.")),
        };
    }

    /// <summary>Null when a TCP connection opens; otherwise "dns", "refused" or "timeout".</summary>
    private static async Task<string?> CanConnectAsync(string host, int port, int timeoutMs)
    {
        try
        {
            using var client = new TcpClient();
            using var cancel = new CancellationTokenSource(timeoutMs);
            await client.ConnectAsync(host, port, cancel.Token);
            return null;
        }
        catch (SocketException ex) when (ex.SocketErrorCode is SocketError.HostNotFound or SocketError.NoData or SocketError.TryAgain)
        {
            return "dns";
        }
        catch (SocketException ex) when (ex.SocketErrorCode == SocketError.ConnectionRefused)
        {
            return "refused";
        }
        catch
        {
            return "timeout";
        }
    }

    private void Remember(string message)
    {
        if (message.IsNullOrEmpty())
        {
            return;
        }
        lock (_logLock)
        {
            foreach (var line in message.Split('\n'))
            {
                var text = line.Trim();
                if (text.Length > 0)
                {
                    _log.Add(text);
                }
            }
            if (_log.Count > 400)
            {
                _log.RemoveRange(0, _log.Count - 300);
            }
        }
    }

    private void ClearLog()
    {
        lock (_logLock)
        {
            _log.Clear();
        }
    }

    /// <summary>The last few lines the core wrote that report a problem, as it wrote them.</summary>
    private string ProblemLines()
    {
        List<string> lines;
        lock (_logLock)
        {
            lines = _log.Where(l => _problemWords.Any(w => l.Contains(w, StringComparison.OrdinalIgnoreCase))).ToList();
        }
        return string.Join(Environment.NewLine, lines.TakeLast(3).Select(l => l.Length > 220 ? l[..220] + "..." : l));
    }

    private static bool LooksLikeHandshake(string lines)
    {
        return _handshakeWords.Any(w => lines.Contains(w, StringComparison.OrdinalIgnoreCase));
    }
}
