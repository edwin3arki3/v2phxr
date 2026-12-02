using System.ComponentModel;
using System.Diagnostics;
using Avalonia.Animation;
using Avalonia.Media.Transformation;
using v2rayN.Desktop.Common;

namespace v2rayN.Desktop.Views;

/// <summary>
/// v2pher: the Home screen, for a <see cref="HomeViewModel" />. The model says what is true; this view decides how it
/// looks: colours by state, the switch's knob, the bars of the four checks, the globe's scene.
/// </summary>
public partial class HomeView : ReactiveUserControl<HomeViewModel>
{
    private static readonly IBrush Ink = new SolidColorBrush(Color.Parse("#EDEBE6"));
    private static readonly IBrush Dim = new SolidColorBrush(Color.Parse("#9B9891"));
    private static readonly IBrush Off = new SolidColorBrush(Color.Parse("#6F6C66"));
    private static readonly IBrush Faint = new SolidColorBrush(Color.Parse("#8A8780"));
    private static readonly IBrush Rail = new SolidColorBrush(Color.Parse("#2E2E31"));
    private static readonly IBrush Green = new SolidColorBrush(Color.Parse("#35E07A"));
    private static readonly IBrush Red = new SolidColorBrush(Color.Parse("#FF5A36"));
    private static readonly IBrush Yellow = new SolidColorBrush(Color.Parse("#FFD21F"));
    private static readonly IBrush RedSoft = new SolidColorBrush(Color.Parse("#FF8A6E"));
    private static readonly IBrush Ground = new SolidColorBrush(Color.Parse("#0B0B0C"));
    private static readonly IBrush Surface = new SolidColorBrush(Color.Parse("#141415"));
    private static readonly IBrush Edge = new SolidColorBrush(Color.Parse("#3D3D40"));

    private readonly DispatcherTimer _second = new() { Interval = TimeSpan.FromSeconds(1) };
    private readonly DispatcherTimer _spin = new(DispatcherPriority.Render) { Interval = TimeSpan.FromMilliseconds(16) };
    private readonly Stopwatch _spinClock = Stopwatch.StartNew();
    private readonly Dictionary<string, Bitmap?> _flags = new(StringComparer.OrdinalIgnoreCase);
    private readonly RotateTransform _rotation = new();
    private HomeViewModel? _bound;

    /// <summary>The user asked for the Servers page.</summary>
    public event EventHandler? OpenServersRequested;

    /// <summary>The user picked a server on the globe: use it, and connect through it.</summary>
    public event Action<ProfileItemModel>? ServerPicked;

    /// <summary>The user's servers, given by the main window; the globe marks the countries they are in.</summary>
    public Func<IReadOnlyList<ProfileItemModel>>? Servers { get; set; }

    private readonly DispatcherTimer _placesTimer = new() { Interval = TimeSpan.FromSeconds(2) };
    private string? _openPlace;

    /// <summary>Counts the servers by country and gives the globe its markers.</summary>
    private void RefreshPlaces()
    {
        try
        {
            var servers = Servers?.Invoke() ?? [];
            var places = servers
                .Select(server => (Server: server, Country: CountryCatalog.Find(ServerCard.FindCountry(server))))
                .Where(pair => pair.Country is { HasLocation: true })
                .GroupBy(pair => pair.Country!.Code)
                .Select(group => new Controls.GlobeControl.Place(group.First().Country!, group.Count(), group.Any(pair => pair.Server.IsActive)))
                .ToList();
            globe.SetPlaces(places);
            if (_openPlace != null && placePanel.IsVisible)
            {
                ShowPlace(_openPlace);
            }
        }
        catch (Exception ex)
        {
            Logging.SaveLog("HomeView.RefreshPlaces", ex);
        }
    }

    /// <summary>Lists the servers of one country, each a button that connects through it.</summary>
    private void ShowPlace(string code)
    {
        var country = CountryCatalog.Find(code);
        var servers = (Servers?.Invoke() ?? [])
            .Where(server => string.Equals(ServerCard.FindCountry(server), code, StringComparison.OrdinalIgnoreCase))
            .ToList();
        if (country == null || servers.Count == 0)
        {
            ClosePicker();
            return;
        }
        _openPlace = code;
        ShowPicker(
            $"{country.Name.ToUpperInvariant()}, {(servers.Count == 1 ? "1 SERVER" : $"{servers.Count} SERVERS")}",
            Flag(code),
            servers,
            "Click a server to connect through it.",
            false,
            server => ServerPicked?.Invoke(server));
    }

    /// <summary>Lists every server, to add one after the route's last hop.</summary>
    private void ShowHopPicker()
    {
        if (ViewModel is not { } vm)
        {
            return;
        }
        _openPlace = null;
        var inRoute = vm.Hops.Select(hop => hop.IndexId).ToHashSet();
        var servers = (Servers?.Invoke() ?? [])
            .Where(server => server.ConfigType != EConfigType.Custom && !(vm.Hops.Count == 1 && inRoute.Contains(server.IndexId)))
            .ToList();
        var last = vm.Hops.Count > 0 ? vm.Hops[^1].Name : null;
        ShowPicker(
            last == null ? "PICK A SERVER" : "ADD A HOP",
            null,
            servers,
            last == null
                ? "Click a server to connect through it."
                : $"Click a server to go through it after {last}. It connects at once.",
            true,
            async server => await vm.AddHopAsync(server.IndexId));
    }

    private void ClosePicker()
    {
        placePanel.IsVisible = false;
        _openPlace = null;
    }

    /// <summary>The panel over the globe that lists servers to pick one from.</summary>
    private void ShowPicker(string title, Bitmap? flag, List<ProfileItemModel> servers, string foot, bool offerNew, Action<ProfileItemModel> onPick)
    {
        imgPlaceFlag.Source = flag;
        imgPlaceFlag.IsVisible = flag != null;
        txtPlaceTitle.Text = title;
        txtPlaceFoot.Text = foot;
        btnPickNew.IsVisible = offerNew;

        placeList.Children.Clear();
        var ordered = servers
            .OrderByDescending(server => server.IsActive)
            .ThenBy(server => server.Delay > 0 ? 0 : (server.Delay == 0 ? 1 : 2))
            .ThenBy(server => server.Delay);
        foreach (var server in ordered)
        {
            var status = server.Delay > 0 ? $"{server.Delay} ms" : (server.Delay < 0 ? "not reachable" : "not tested");
            var statusBrush = server.Delay > 0 ? (server.Delay > 800 ? Yellow : Green) : (server.Delay < 0 ? Red : Dim);
            var row = new DockPanel();
            var right = new TextBlock
            {
                Text = server.IsActive ? "IN USE" : status,
                Foreground = server.IsActive ? Green : statusBrush,
                FontSize = 11,
                VerticalAlignment = Avalonia.Layout.VerticalAlignment.Center,
                Margin = new Thickness(10, 0, 0, 0),
            };
            right.Classes.Add("label");
            DockPanel.SetDock(right, Dock.Right);
            row.Children.Add(right);
            var serverFlag = Flag(ServerCard.FindCountry(server));
            if (serverFlag != null)
            {
                var image = new Image { Source = serverFlag, Height = 12, Margin = new Thickness(0, 0, 8, 0), VerticalAlignment = Avalonia.Layout.VerticalAlignment.Center };
                DockPanel.SetDock(image, Dock.Left);
                row.Children.Add(image);
            }
            row.Children.Add(new TextBlock
            {
                Text = string.IsNullOrWhiteSpace(server.Remarks) ? server.Address : server.Remarks,
                Foreground = Ink,
                FontSize = 13,
                FontWeight = FontWeight.Medium,
                TextTrimming = TextTrimming.CharacterEllipsis,
                VerticalAlignment = Avalonia.Layout.VerticalAlignment.Center,
            });
            var button = new Button
            {
                Content = row,
                Height = 40,
                Padding = new Thickness(12, 0),
                Background = Ground,
                BorderBrush = server.IsActive ? Green : Edge,
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(8),
                Cursor = new Cursor(StandardCursorType.Hand),
                HorizontalAlignment = Avalonia.Layout.HorizontalAlignment.Stretch,
                HorizontalContentAlignment = Avalonia.Layout.HorizontalAlignment.Stretch,
                Template = this.FindResource("BareButton") as Avalonia.Controls.Templates.IControlTemplate,
            };
            var picked = server;
            button.Click += (_, _) =>
            {
                ClosePicker();
                onPick(picked);
            };
            placeList.Children.Add(button);
        }
        placePanel.IsVisible = true;
    }

    /// <summary>Set by the main window: opens the editor of a new server of the given kind; gives back its id once saved.</summary>
    public Func<EConfigType, string?, Task<string?>>? AddNewServer { get; set; }

    private string _routeShown = "-";

    /// <summary>
    /// The route under the buttons: the server in use, or the hops of the chain with an arrow between them. A hop of
    /// a chain shows a cross under the pointer; a click takes it out of the chain, and the connection goes on
    /// without it.
    /// </summary>
    private void PaintRoute()
    {
        if (ViewModel is not { } vm)
        {
            return;
        }
        btnSaveChain.IsVisible = vm.IsChain && vm.ChainUnsaved;
        var servers = (Servers?.Invoke() ?? []).ToDictionary(server => server.IndexId ?? string.Empty, server => server);
        var key = $"{vm.HopsVersion}|{vm.IsChain}|{servers.Count}|" + string.Join(",", vm.Hops.Select(hop => hop.IndexId));
        if (key == _routeShown)
        {
            return;
        }
        _routeShown = key;

        routeStrip.Children.Clear();
        routeBox.IsVisible = vm.IsChain && vm.Hops.Count > 0;
        if (!routeBox.IsVisible)
        {
            return;
        }
        txtRoute.Text = vm.ChainUnsaved
            ? $"CHAIN OF {vm.Hops.Count}, NOT SAVED. HOVER A HOP TO REMOVE IT"
            : $"CHAIN OF {vm.Hops.Count}. HOVER A HOP TO REMOVE IT";
        for (var i = 0; i < vm.Hops.Count; i++)
        {
            var hop = vm.Hops[i];
            if (i > 0)
            {
                routeStrip.Children.Add(new TextBlock
                {
                    Text = "\u2192",
                    Foreground = Dim,
                    FontSize = 14,
                    Margin = new Thickness(6, 0, 6, 6),
                    VerticalAlignment = Avalonia.Layout.VerticalAlignment.Center,
                });
            }
            var content = new StackPanel { Orientation = Avalonia.Layout.Orientation.Horizontal, Spacing = 7 };
            if (servers.TryGetValue(hop.IndexId, out var server) && Flag(ServerCard.FindCountry(server)) is { } hopFlag)
            {
                content.Children.Add(new Image { Source = hopFlag, Height = 12, VerticalAlignment = Avalonia.Layout.VerticalAlignment.Center });
            }
            content.Children.Add(new TextBlock
            {
                Text = hop.Name,
                MaxWidth = 150,
                Foreground = Ink,
                FontSize = 12,
                FontWeight = FontWeight.Medium,
                TextTrimming = TextTrimming.CharacterEllipsis,
                VerticalAlignment = Avalonia.Layout.VerticalAlignment.Center,
            });
            var cross = new TextBlock
            {
                Text = "\u00D7",
                Foreground = RedSoft,
                FontSize = 15,
                FontWeight = FontWeight.SemiBold,
                VerticalAlignment = Avalonia.Layout.VerticalAlignment.Center,
            };
            cross.Classes.Add("cross");
            content.Children.Add(cross);

            var chip = new Button
            {
                Content = content,
                Height = 30,
                MinHeight = 30,
                Padding = new Thickness(10, 0, 8, 0),
                Margin = new Thickness(0, 0, 0, 6),
                Background = Surface,
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(8),
                Cursor = new Cursor(StandardCursorType.Hand),
                Template = this.FindResource("BareButton") as Avalonia.Controls.Templates.IControlTemplate,
            };
            chip.Classes.Add("hop");
            chip.Classes.Add("removable");
            ToolTip.SetTip(chip, $"Remove {hop.Name} from the chain. The connection goes on without it.");
            var index = i;
            chip.Click += async (_, _) => await vm.RemoveHopAsync(index);
            routeStrip.Children.Add(chip);
        }
    }

    /// <summary>The user asked to build a proxy chain.</summary>
    public event EventHandler? OpenChainRequested;

    /// <summary>The user asked for the Excluded apps window.</summary>
    public event EventHandler? OpenExcludedAppsRequested;

    public HomeView()
    {
        InitializeComponent();
        knobSpinner.RenderTransform = _rotation;

        // Colours change with a short fade rather than at once: the switch, and the bars of the four checks.
        btnSwitch.Transitions =
        [
            new BrushTransition { Property = BackgroundProperty, Duration = TimeSpan.FromMilliseconds(350) },
            new BrushTransition { Property = BorderBrushProperty, Duration = TimeSpan.FromMilliseconds(350) },
        ];
        foreach (var bar in new[] { bar1, bar2, bar3, bar4 })
        {
            bar.Transitions = [new BrushTransition { Property = Border.BackgroundProperty, Duration = TimeSpan.FromMilliseconds(300) }];
        }
        foreach (var dot in new[] { dotStatus, dotIp })
        {
            dot.Transitions = [new BrushTransition { Property = Avalonia.Controls.Shapes.Shape.FillProperty, Duration = TimeSpan.FromMilliseconds(300) }];
        }

        btnSwitch.Click += async (_, _) =>
        {
            if (ViewModel is { } vm)
            {
                await vm.ToggleAsync();
            }
        };
        btnRetry.Click += async (_, _) =>
        {
            if (ViewModel is { } vm)
            {
                await vm.RetryAsync();
            }
        };
        chkProxy.Click += async (_, _) =>
        {
            if (ViewModel is { } vm)
            {
                await vm.SetProxyAsync(!vm.UseProxy);
            }
        };
        chkTun.Click += async (_, _) =>
        {
            if (ViewModel is not { } vm)
            {
                return;
            }
            if (!vm.UseTun && vm.TunNeedsAdmin)
            {
                // As v2rayN does: no question, v2pher starts itself again as administrator, and reconnects by itself
                // if it was connected
                await vm.RestartAsAdminForTunAsync(vm.State is EHomeState.On or EHomeState.Connecting);
                return;
            }
            await vm.SetTunAsync(!vm.UseTun);
        };
        btnLeakFix.Click += async (_, _) =>
        {
            if (ViewModel is { } vm)
            {
                await vm.FixLeakAsync();
            }
        };
        btnLeakAgain.Click += async (_, _) =>
        {
            if (ViewModel is { } vm)
            {
                await vm.CheckLeakAgainAsync();
            }
        };
        btnFailAdmin.Click += async (_, _) =>
        {
            if (ViewModel is { } vm)
            {
                await vm.RestartAsAdminForTunAsync(true);
            }
        };
        btnFailNoTun.Click += async (_, _) =>
        {
            if (ViewModel is { } vm)
            {
                await vm.ConnectWithoutTunAsync();
            }
        };
        globe.PlaceClicked += place => ShowPlace(place.Country.Code);
        btnPlaceClose.Click += (_, _) => ClosePicker();
        _placesTimer.Tick += (_, _) => RefreshPlaces();
        AttachedToVisualTree += (_, _) =>
        {
            RefreshPlaces();
            _placesTimer.Start();
        };
        DetachedFromVisualTree += (_, _) => _placesTimer.Stop();
        btnChange.Click += (_, _) => OpenServersRequested?.Invoke(this, EventArgs.Empty);
        btnChain.Click += (_, _) => ShowHopPicker();
        btnSaveChain.Click += async (_, _) =>
        {
            if (ViewModel is { } vm)
            {
                await vm.SaveChainAsync();
            }
        };

        // A brand-new server as the next hop: the kind is picked here, its own form asks for the rest
        var kinds = new MenuFlyout();
        void Kind(string header, EConfigType type, string? quickKind = null)
        {
            var item = new MenuItem { Header = header };
            item.Click += async (_, _) =>
            {
                ClosePicker();
                if (AddNewServer == null || ViewModel is not { } vm)
                {
                    return;
                }
                var id = await AddNewServer(type, quickKind);
                if (!string.IsNullOrEmpty(id))
                {
                    await vm.AddHopAsync(id);
                }
            };
            kinds.Items.Add(item);
        }
        Kind("VLESS", EConfigType.VLESS);
        Kind("VMess", EConfigType.VMess);
        Kind("Trojan", EConfigType.Trojan);
        Kind("Shadowsocks", EConfigType.Shadowsocks);
        Kind("Hysteria2", EConfigType.Hysteria2);
        Kind("WireGuard", EConfigType.WireGuard);
        Kind("TUIC", EConfigType.TUIC);
        Kind("SOCKS", EConfigType.SOCKS);
        Kind("HTTP", EConfigType.HTTP);
        kinds.Items.Add(new Separator());
        Kind("SSH", EConfigType.SSH, QuickServerViewModel.KindSsh);
        Kind("MasterDNS tunnel", EConfigType.SOCKS, TunnelHelperManager.MasterDns);
        Kind("DNSTT tunnel", EConfigType.SOCKS, TunnelHelperManager.Dnstt);
        kinds.Items.Add(new Separator());
        Kind("Aether (WARP, Psiphon, Tor)", EConfigType.Aether);
        btnPickNew.Flyout = kinds;
        btnFailServers.Click += (_, _) => OpenServersRequested?.Invoke(this, EventArgs.Empty);
        btnExcluded.Click += (_, _) => OpenExcludedAppsRequested?.Invoke(this, EventArgs.Empty);
        btnCopyLog.Click += async (_, _) =>
        {
            if (ViewModel is { } vm)
            {
                await AvaUtils.SetClipboardData(this, $"{vm.FailTitle}{Environment.NewLine}{vm.FailText}{Environment.NewLine}{vm.StepLine}{Environment.NewLine}{vm.FailLog}");
            }
        };

        _second.Tick += (_, _) => ViewModel?.Tick();
        _spin.Tick += (_, _) =>
        {
            // By the clock, not by the tick, so the turn is even whatever the frame rate is
            _rotation.Angle = _spinClock.Elapsed.TotalSeconds * 400 % 360;
        };

        this.WhenAnyValue(v => v.ViewModel).Subscribe(Bind);
        AttachedToVisualTree += (_, _) => _second.Start();
        DetachedFromVisualTree += (_, _) =>
        {
            _second.Stop();
            _spin.Stop();
        };
    }

    private async void AskToSaveChain()
    {
        try
        {
            if (ViewModel is not { } vm || !vm.ChainUnsaved)
            {
                return;
            }
            var answer = await UI.ShowYesNo("The chain is connected and working. Save it as a preset, so that you can pick it again later? It stays connected either way.");
            if (answer == ButtonResult.Yes)
            {
                await vm.SaveChainAsync();
            }
        }
        catch (Exception ex)
        {
            Logging.SaveLog("HomeView.AskToSaveChain", ex);
        }
    }

    private void Bind(HomeViewModel? vm)
    {
        if (_bound != null)
        {
            _bound.PropertyChanged -= OnModelChanged;
            _bound.ChainWorked -= OnChainWorked;
            _bound.HopFailed -= OnHopFailed;
        }
        _bound = vm;
        if (vm != null)
        {
            vm.PropertyChanged += OnModelChanged;
            vm.ChainWorked += OnChainWorked;
            vm.HopFailed += OnHopFailed;
            Apply();
        }
    }

    private void OnHopFailed(string id, string name)
    {
        Dispatcher.UIThread.Post(async () =>
        {
            try
            {
                var answer = await UI.ShowYesNo($"No traffic came through \"{name}\" within a minute, so it was taken out of the chain. You are connected through the route you had before it.\n\nTry adding it again?");
                if (answer == ButtonResult.Yes && ViewModel is { } vm)
                {
                    await vm.AddHopAsync(id);
                }
            }
            catch (Exception ex)
            {
                Logging.SaveLog("HomeView.OnHopFailed", ex);
            }
        });
    }

    private void OnChainWorked()
    {
        Dispatcher.UIThread.Post(AskToSaveChain);
    }

    private void OnModelChanged(object? sender, PropertyChangedEventArgs e)
    {
        if (Dispatcher.UIThread.CheckAccess())
        {
            Apply();
        }
        else
        {
            Dispatcher.UIThread.Post(Apply);
        }
    }

    private void Apply()
    {
        if (ViewModel is not { } vm)
        {
            return;
        }
        var state = vm.State;
        var on = state == EHomeState.On;
        var busy = state is EHomeState.Connecting or EHomeState.Disconnecting;
        var failed = state == EHomeState.Failed;
        var leak = on && vm.LeakFound;
        var accent = on ? (leak ? Yellow : Green) : (failed ? Red : (busy ? Ink : Off));

        // Headline
        dotStatus.Fill = accent;
        txtStatus.Text = vm.StatusWord;
        txtLine1.Text = vm.Line1;
        txtLine2.Text = vm.Line2;
        txtSub.Text = vm.Sub;
        var flag = Flag(vm.CountryCode);
        imgFlag.Source = flag;
        flagBox.IsVisible = flag != null && state != EHomeState.Off;

        // The switch
        btnSwitch.Background = on ? accent : Surface;
        btnSwitch.BorderBrush = on ? accent : (failed ? Red : Edge);
        txtSwitch.Text = state switch
        {
            EHomeState.On => "CONNECTED",
            EHomeState.Connecting => "CONNECTING",
            EHomeState.Disconnecting => "CLOSING",
            EHomeState.Failed => "TRY AGAIN",
            _ => "CONNECT",
        };
        txtSwitch.Foreground = on ? Ground : (failed ? RedSoft : Ink);
        txtSwitch.HorizontalAlignment = on ? Avalonia.Layout.HorizontalAlignment.Left : Avalonia.Layout.HorizontalAlignment.Right;
        knob.Background = on ? Ground : Ink;
        knob.RenderTransform = TransformOperations.Parse(on ? "translateX(184px)" : "translateX(0px)");
        knobPath.Stroke = on ? accent : Ground;
        knobIcon.IsVisible = !busy;
        knobSpinner.IsVisible = busy;
        if (busy)
        {
            _spin.Start();
        }
        else
        {
            _spin.Stop();
        }

        // The four checks
        Border[] bars = [bar1, bar2, bar3, bar4];
        TextBlock[] labels = [lab1, lab2, lab3, lab4];
        var steps = (vm.StepStates ?? "0000").PadRight(4, '0');
        for (var i = 0; i < 4; i++)
        {
            var (bar, text) = steps[i] switch
            {
                '1' => (Ink, Ink),
                '2' => (Green, Ink),
                '3' => (Red, RedSoft),
                '4' => (Faint, Dim),
                _ => (Rail, Faint),
            };
            bars[i].Background = bar;
            labels[i].Foreground = text;
        }
        txtStepLine.Text = vm.StepLine;
        txtStepLine.Foreground = failed ? RedSoft : Dim;
        txtExcluded.Text = vm.ExcludedText;
        chkProxyBox.Background = vm.UseProxy ? Ink : Brushes.Transparent;
        chkProxyBox.BorderBrush = vm.UseProxy ? Ink : Off;
        chkProxyTick.IsVisible = vm.UseProxy;
        chkTunBox.Background = vm.UseTun ? Ink : Brushes.Transparent;
        chkTunBox.BorderBrush = vm.UseTun ? Ink : Off;
        chkTunTick.IsVisible = vm.UseTun;

        // Why it failed
        failPanel.IsVisible = failed && !vm.FailTitle.IsNullOrEmpty();
        txtFailTitle.Text = vm.FailTitle;
        txtFailText.Text = vm.FailText;
        txtFailLog.Text = vm.FailLog;
        failLogBox.IsVisible = !vm.FailLog.IsNullOrEmpty();
        // When only administrator rights are missing, the two ways out take the place of Retry
        btnFailAdmin.IsVisible = vm.FailNeedsAdmin;
        btnFailNoTun.IsVisible = vm.FailNeedsAdmin;
        btnRetry.IsVisible = !vm.FailNeedsAdmin;
        btnFailServers.IsVisible = !vm.FailNeedsAdmin;
        btnCopyLog.IsVisible = !vm.FailNeedsAdmin;

        PaintRoute();

        // A leak
        leakBar.IsVisible = leak;
        txtLeakTitle.Text = vm.LeakText == "IPv6 leak" ? "IPv6 leak detected" : "IP leak detected";
        txtLeak.Text = vm.LeakMessage;
        valLeak.Text = on ? vm.LeakText : "Not running";
        valLeak.Foreground = !on ? Dim : (leak ? Yellow : (vm.LeakText == "No leaks" ? Green : Dim));
        ToolTip.SetTip(valLeak, vm.LeakText switch
        {
            "TUN only" => "On this system the leak check runs when TUN is on.",
            "No answer" => "The services that report an address did not answer through both paths. The check runs again within a minute.",
            _ => null,
        });

        // The strip of facts
        labIp.Text = vm.IpLabel;
        dotIp.Fill = accent;
        valIp.Text = vm.Ip;
        // The whole address on hover, for one too long for its cell
        ToolTip.SetTip(valIp, vm.Ip);
        valLocation.Text = vm.Location;
        valClock.Text = vm.Clock;
        valDown.Text = on ? vm.DownTotal.Replace(" total", string.Empty) : "0 B";
        valUp.Text = on ? vm.UpTotal.Replace(" total", string.Empty) : "0 B";
        labDown.Text = on ? $"DOWNLOADED, {vm.Down} NOW".ToUpperInvariant() : "DOWNLOADED";
        labUp.Text = on ? $"UPLOADED, {vm.Up} NOW".ToUpperInvariant() : "UPLOADED";
        valDelay.Text = vm.Delay;
        var facts = on ? Ink : Dim;
        valIp.Foreground = facts;
        valLocation.Foreground = facts;
        valClock.Foreground = facts;
        valDown.Foreground = facts;
        valUp.Foreground = facts;
        valDelay.Foreground = facts;

        globe.SetScene(state, CountryCatalog.Find(vm.CountryCode), CountryCatalog.Find(vm.YouCountryCode), flag, leak, Flag(vm.YouCountryCode));

        // A chain is drawn through its hops: every hop before the last is a stop on the way to the exit
        var via = new List<(CountryInfo Country, IImage? Flag)>();
        if (vm.IsChain && vm.Hops.Count > 1 && state != EHomeState.Off)
        {
            var known = (Servers?.Invoke() ?? []).ToDictionary(server => server.IndexId ?? string.Empty, server => server);
            foreach (var hop in vm.Hops.Take(vm.Hops.Count - 1))
            {
                if (known.TryGetValue(hop.IndexId, out var server)
                    && CountryCatalog.Find(ServerCard.FindCountry(server)) is { HasLocation: true } country)
                {
                    via.Add((country, Flag(country.Code)));
                }
            }
        }
        globe.SetVia(via);
    }

    private Bitmap? Flag(string? code)
    {
        if (code.IsNullOrEmpty())
        {
            return null;
        }
        if (_flags.TryGetValue(code, out var cached))
        {
            return cached;
        }
        Bitmap? bitmap = null;
        try
        {
            bitmap = new Bitmap(AssetLoader.Open(new Uri($"avares://v2pher/Assets/Flags/{code.ToLowerInvariant()}.png")));
        }
        catch
        {
        }
        _flags[code] = bitmap;
        return bitmap;
    }
}
