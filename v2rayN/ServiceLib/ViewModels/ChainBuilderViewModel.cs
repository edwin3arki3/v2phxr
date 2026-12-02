namespace ServiceLib.ViewModels;

/// <summary>v2pher: one hop of a chain being built, or one server that can be added to it.</summary>
public class ChainHop
{
    public ProfileItem Profile { get; init; }

    /// <summary>1 for the hop traffic enters first.</summary>
    public int Number { get; init; }

    public string NumberText => Number.ToString("00");
    public string Name => Profile.Remarks.IsNullOrEmpty() ? (Profile.Address ?? "Server") : Profile.Remarks;
    public string Kind { get; init; }
    public bool IsFirst { get; init; }
    public bool IsLast { get; init; }
    public bool NotFirst => !IsFirst;
    public bool NotLast => !IsLast;

    /// <summary>What the hop does in the chain, in words.</summary>
    public string Role => IsFirst && IsLast
        ? "The only hop: add another to make a chain"
        : (IsFirst ? "Entry: the server you connect to" : (IsLast ? "Exit: the address sites see" : "In the middle"));
}

/// <summary>
/// v2pher: the chain builder. A proxy chain sends traffic through several of the user's servers, one after the other:
/// from this computer to the first hop, through it to the second, and so on; sites see the last hop. Any server can be a
/// hop: an ordinary config, a DNS tunnel (MasterDNS, DNSTT), an SSH server, an Aether profile (WARP, Psiphon, Tor), an
/// auto-select group, or another chain. The chain is saved as the base's own proxy chain profile, so the cores run it
/// as they always have; what is new is how it is put together.
/// </summary>
public partial class ChainBuilderViewModel : MyReactiveObject, ICloseable
{
    public event EventHandler? RequestClose;

    [Reactive] public partial string Remarks { get; set; }
    [Reactive] public partial string Search { get; set; }
    [Reactive] public partial string Error { get; set; }

    /// <summary>The chain in words, hop by hop: "You, then A, then B, then the internet".</summary>
    [Reactive] public partial string Summary { get; set; }

    /// <summary>Which core will run the chain, and why, for the user to read.</summary>
    [Reactive] public partial string CoreNote { get; set; }

    public ObservableCollection<ChainHop> Hops { get; } = [];
    public ObservableCollection<ChainHop> Available { get; } = [];

    public ReactiveCommand<RxVoid, RxVoid> SaveCmd { get; }

    public bool IsNew { get; }

    private readonly ProfileItem _item;
    private readonly List<ProfileItem> _chain = [];
    private List<ProfileItem> _all = [];
    private bool _startedFromCurrent;

    public ChainBuilderViewModel(ProfileItem item)
    {
        _config = ConfigTextHandler.Config;
        _item = item.IndexId.IsNullOrEmpty() ? item : JsonUtils.DeepCopy(item);
        _item.ConfigType = EConfigType.ProxyChain;
        IsNew = item.IndexId.IsNullOrEmpty();
        Remarks = _item.Remarks ?? string.Empty;
        Search = string.Empty;
        Error = string.Empty;
        Summary = string.Empty;
        CoreNote = string.Empty;

        SaveCmd = ReactiveCommand.CreateFromTask(SaveAsync);
        this.WhenAnyValue(x => x.Search).Subscribe(_ => ShowAvailable());

        _ = LoadAsync();
    }

    private async Task LoadAsync()
    {
        try
        {
            var all = await ConfigDbQuery.ProfileItems(string.Empty) ?? [];
            // A custom configuration is a whole config of its own and cannot be a hop; a chain cannot contain itself.
            _all = all.Where(p => p.ConfigType != EConfigType.Custom && p.IndexId != _item.IndexId).ToList();

            var ids = Utils.String2List(_item.GetProtocolExtra().ChildItems) ?? [];
            _chain.AddRange(await ConfigDbQuery.GetProfileItemsOrderedByIndexIds(ids));

            // A new chain starts from the server in use: that is the one the user is connected through, or would
            // connect through, so what is added next goes after it. It can be moved or removed like any hop.
            if (IsNew && _chain.Count == 0)
            {
                var current = await ConfigTextHandler.GetDefaultServer();
                var inList = current == null ? null : _all.FirstOrDefault(p => p.IndexId == current.IndexId);
                if (inList != null)
                {
                    _chain.Add(inList);
                    _startedFromCurrent = true;
                }
            }
        }
        catch (Exception ex)
        {
            Logging.SaveLog("ChainBuilder", ex);
        }
        Refresh();
    }

    /// <summary>What a server is, in a few words, for its row.</summary>
    private static string KindOf(ProfileItem profile)
    {
        if (TunnelHelperManager.IsTunnel(profile))
        {
            return $"{TunnelHelperManager.NameOf(profile.GetProtocolExtra().TunnelKind)} tunnel";
        }
        return profile.ConfigType switch
        {
            EConfigType.ProxyChain => "Proxy chain",
            EConfigType.PolicyGroup => "Auto-select group",
            EConfigType.Aether => "Aether (WARP, Psiphon, Tor)",
            EConfigType.Outbound => "Custom outbound",
            _ => profile.Address.IsNullOrEmpty() ? profile.ConfigType.ToString() : $"{profile.ConfigType}  ·  {profile.Address}:{profile.Port}",
        };
    }

    private void Refresh()
    {
        Hops.Clear();
        for (var i = 0; i < _chain.Count; i++)
        {
            Hops.Add(new ChainHop
            {
                Profile = _chain[i],
                Number = i + 1,
                Kind = KindOf(_chain[i]),
                IsFirst = i == 0,
                IsLast = i == _chain.Count - 1,
            });
        }
        ShowAvailable();

        Summary = _chain.Count == 0
            ? "The chain is empty. Add the server you want to connect to first, then the one to go through next."
            : _chain.Count == 1 && _startedFromCurrent
            ? $"You  \u2192  {(_chain[0].Remarks.IsNullOrEmpty() ? _chain[0].Address : _chain[0].Remarks)}  \u2192  the internet.   This is the server you are using now; add the one to go through after it."
            : "You  →  " + string.Join("  →  ", _chain.Select(p => p.Remarks.IsNullOrEmpty() ? p.Address : p.Remarks)) + "  →  the internet";
        var (_, note) = PickCore();
        CoreNote = note;
        Error = string.Empty;
    }

    private void ShowAvailable()
    {
        Available.Clear();
        var text = (Search ?? string.Empty).Trim();
        foreach (var profile in _all)
        {
            if (text.Length > 0
                && !(profile.Remarks ?? string.Empty).Contains(text, StringComparison.OrdinalIgnoreCase)
                && !(profile.Address ?? string.Empty).Contains(text, StringComparison.OrdinalIgnoreCase))
            {
                continue;
            }
            Available.Add(new ChainHop { Profile = profile, Kind = KindOf(profile) });
        }
    }

    /// <summary>
    /// Adds a server that does not exist yet: opens the editor of the chosen kind, and when it is saved puts the new
    /// server at the end of the chain. <paramref name="quickKind" /> is "ssh", "masterdns" or "dnstt" for the kinds
    /// with the v2pher editor; otherwise <paramref name="type" /> says which of the base's kinds to fill in.
    /// </summary>
    public async Task AddNewAsync(EConfigType type, string? quickKind = null)
    {
        try
        {
            var before = (await ConfigDbQuery.ProfileItems(string.Empty) ?? []).Select(p => p.IndexId).ToHashSet();
            ProfileItem item = new()
            {
                Subid = _config.SubIndexId,
                ConfigType = type,
                IsSub = false,
            };
            bool saved;
            if (quickKind != null)
            {
                saved = await AppManager.Instance.WindowDialog.ShowDialogAsync(new QuickServerViewModel(item, quickKind));
            }
            else if (type == EConfigType.Aether)
            {
                saved = await AppManager.Instance.WindowDialog.ShowDialogAsync(new AddServerAetherViewModel(item));
            }
            else
            {
                saved = await AppManager.Instance.WindowDialog.ShowDialogAsync(new AddServerViewModel(item));
            }
            if (!saved)
            {
                return;
            }

            // Whatever is in the list now and was not before is what was just added
            var all = await ConfigDbQuery.ProfileItems(string.Empty) ?? [];
            _all = all.Where(p => p.ConfigType != EConfigType.Custom && p.IndexId != _item.IndexId).ToList();
            _chain.AddRange(_all.Where(p => !before.Contains(p.IndexId)));
            Refresh();
        }
        catch (Exception ex)
        {
            Logging.SaveLog("ChainBuilder", ex);
            Error = "The new server could not be added.";
        }
    }

    public void Add(ChainHop? hop)
    {
        if (hop?.Profile != null)
        {
            _chain.Add(hop.Profile);
            Refresh();
        }
    }

    public void Remove(ChainHop? hop)
    {
        if (hop != null && hop.Number >= 1 && hop.Number <= _chain.Count)
        {
            _chain.RemoveAt(hop.Number - 1);
            Refresh();
        }
    }

    /// <summary>Moves a hop one place towards the entry (-1) or the exit (+1).</summary>
    public void Move(ChainHop? hop, int by)
    {
        if (hop == null)
        {
            return;
        }
        var from = hop.Number - 1;
        var to = from + by;
        if (from < 0 || from >= _chain.Count || to < 0 || to >= _chain.Count)
        {
            return;
        }
        (_chain[from], _chain[to]) = (_chain[to], _chain[from]);
        Refresh();
    }

    /// <summary>
    /// One core runs the whole chain. Xray runs it when it speaks every hop; sing-box when it does. Some kinds only one
    /// of them speaks (SSH, TUIC, AnyTLS and Naive: sing-box; Aether: Xray), and a chain cannot mix the two sides.
    /// </summary>
    private (ECoreType? Core, string Note) PickCore()
    {
        return PickCoreFor(_chain);
    }

    /// <summary>The core that can run these hops as one chain, with what to tell the user; no core when none can.</summary>
    public static (ECoreType? Core, string Note) PickCoreFor(IReadOnlyList<ProfileItem> _chain)
    {
        var plain = _chain.Where(p => !p.ConfigType.IsGroupType() && p.ConfigType != EConfigType.Outbound).ToList();
        var notXray = plain.Where(p => !Global.XraySupportConfigType.Contains(p.ConfigType)).ToList();
        var notSingbox = plain.Where(p => !Global.SingboxSupportConfigType.Contains(p.ConfigType)).ToList();
        if (notXray.Count == 0)
        {
            return (ECoreType.Xray, _chain.Count == 0 ? string.Empty : "The Xray core will run this chain.");
        }
        if (notSingbox.Count == 0)
        {
            var why = string.Join(", ", notXray.Select(p => p.ConfigType.ToString()).Distinct());
            return (ECoreType.sing_box, $"The sing-box core will run this chain, because it has a hop only sing-box speaks ({why}).");
        }
        var left = string.Join(", ", notSingbox.Select(p => $"{p.Remarks} ({p.ConfigType})"));
        var right = string.Join(", ", notXray.Select(p => $"{p.Remarks} ({p.ConfigType})"));
        return (null, $"These hops cannot be in one chain: {left} needs the Xray core, and {right} needs the sing-box core. Remove one side.");
    }

    private async Task SaveAsync()
    {
        if (Remarks.Trim().Length == 0)
        {
            Error = "Give the chain a name.";
            return;
        }
        if (_chain.Count < 2)
        {
            Error = "A chain needs at least two hops: the server you connect to, and the one to go through next.";
            return;
        }
        var (core, note) = PickCore();
        if (core == null)
        {
            Error = note;
            return;
        }

        _item.Remarks = Remarks.Trim();
        _item.ConfigType = EConfigType.ProxyChain;
        _item.CoreType = core;
        var extra = _item.GetProtocolExtra() with
        {
            ChildItems = Utils.List2String(_chain.Select(p => p.IndexId).ToList()),
            SubChildItems = null,
            Filter = null,
        };

        // PattN: a chain can have one Aether hop, and sing-box runs none
        var aetherProblem = AetherMembers.SaveProblem(EConfigType.ProxyChain, core.Value, await AetherMembers.EditorMembersAsync(_chain, extra));
        if (aetherProblem != null)
        {
            Error = aetherProblem;
            return;
        }

        _item.SetProtocolExtra(extra);
        if (await ConfigDbHandler.AddServerCommon(_item) == 0)
        {
            if (IsNew)
            {
                // A chain is built to be used: the new one becomes the server the switch connects through
                await ConfigTextHandler.SetDefaultServerIndex(_item.IndexId);
            }
            NoticeManager.Instance.Enqueue(ResUI.OperationSuccess);
            RequestClose?.Invoke(this, EventArgs.Empty);
        }
        else
        {
            Error = "The chain could not be saved.";
        }
    }
}
