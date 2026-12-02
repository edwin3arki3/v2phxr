using Avalonia.Controls.DataGridDragDrop;
using Avalonia.VisualTree;
using DialogHostAvalonia;
using v2rayN.Desktop.Common;

namespace v2rayN.Desktop.Views;

public partial class ProfilesView : ReactiveUserControl<ProfilesViewModel>
{
    private static Config _config;
    private static readonly string _tag = "ProfilesView";
    private bool _isDndRegistered = false;

    // v2pher: the ways to add a server sit on this page, but the commands belong to the main window, which wires them
    /// <summary>The user asked for a subscription to be fetched now; the main window does it.</summary>
    public event Action<string>? SubscriptionUpdateRequested;

    public Button AddServerButton => btnAddServer;
    public Button ChainButton => btnChain;

    #region v2pher: cards

    private readonly DispatcherTimer _cardsTimer = new() { Interval = TimeSpan.FromSeconds(1) };
    private EServerSort _sort = EServerSort.MostUsed;
    private string _cardsSignature = "-";

    private void InitCards()
    {
        // The order of the cards, as the picker lists them
        EServerSort[] sorts = [EServerSort.MostUsed, EServerSort.Fastest, EServerSort.Name, EServerSort.Location];
        cmbSort.ItemsSource = new List<string> { "Most used first", "Fastest first", "By name", "By location" };
        cmbSort.SelectedIndex = 0;
        cmbSort.SelectionChanged += (_, _) =>
        {
            var index = cmbSort.SelectedIndex;
            if (index >= 0 && index < sorts.Length)
            {
                _sort = sorts[index];
                BuildCards(true);
            }
        };
        btnSite.Click += (_, _) =>
        {
            siteBar.IsVisible = true;
            txtSite.Focus();
        };
        btnSiteGo.Click += async (_, _) => await CheckSiteAsync();
        btnSiteDone.Click += async (_, _) => await EndSiteCheckAsync();
        txtSite.KeyDown += async (_, e) =>
        {
            if (e.Key == Key.Enter)
            {
                await CheckSiteAsync();
            }
        };
        btnViewCards.Click += (_, _) => ShowTable(false);
        btnViewTable.Click += (_, _) => ShowTable(true);

        // The servers change from many places (tests, subscriptions, the active one, traffic); looking once a second
        // and making the cards again only when what they show has changed covers all of them.
        _cardsTimer.Tick += (_, _) => BuildCards(false);
        AttachedToVisualTree += (_, _) =>
        {
            BuildCards(true);
            _cardsTimer.Start();
        };
        DetachedFromVisualTree += (_, _) => _cardsTimer.Stop();
    }

    private void ShowTable(bool table)
    {
        btnViewCards.Classes.Set("on", !table);
        btnViewTable.Classes.Set("on", table);
        cardsHost.IsVisible = !table;
        cmbSort.IsVisible = !table;
        lstProfiles.IsVisible = table;
        tableBar.IsVisible = table;
    }

    private void BuildCards(bool force)
    {
        if (ViewModel is not { } vm || (!force && !cardsHost.IsEffectivelyVisible))
        {
            return;
        }
        var stats = StatisticsManager.Instance.ServerStat ?? [];
        var items = vm.ProfileItems.ToList();
        TestNewServers(items);
        ServerStatItem? StatOf(ProfileItemModel item) => stats.FirstOrDefault(t => t.IndexId == item.IndexId);

        // Chains have a section of their own; what is left are the servers
        var chains = items.Where(i => i.ConfigType == EConfigType.ProxyChain).ToList();
        var servers = items.Where(i => i.ConfigType != EConfigType.ProxyChain).ToList();
        LoadChainHops(chains);
        LoadSubs();

        var signature = $"{_sort}:" + string.Join(";", items.Select(i => ServerCard.Signature(i, StatOf(i))))
            + "|" + string.Join(";", chains.Select(c => c.IndexId + "=" + string.Join(",", (_chainHops.GetValueOrDefault(c.IndexId ?? string.Empty) ?? []).Select(h => h.Id + h.Name))));
        if (!force && signature == _cardsSignature)
        {
            return;
        }
        _cardsSignature = signature;

        var byId = items.ToDictionary(i => i.IndexId ?? string.Empty, i => i);
        lstChains.ItemsSource = chains.Select(chain => new ChainCard
        {
            Card = new ServerCard(chain, StatOf(chain)),
            Hops = (_chainHops.GetValueOrDefault(chain.IndexId ?? string.Empty) ?? [])
                .Select((hop, index) => new ChainHopChip
                {
                    Name = hop.Name,
                    // The country of a hop: what is known of the server in this group, else a flag in its name
                    Flag = ServerCard.FlagOf(ServerCard.FindCountry(byId.GetValueOrDefault(hop.Id) ?? new ProfileItemModel { Remarks = hop.Name })),
                    ShowArrow = index > 0,
                })
                .ToList(),
        }).ToList();
        chainsBox.IsVisible = chains.Count > 0;
        txtServersLabel.IsVisible = chains.Count > 0 || subsBox.IsVisible;
        PaintSite(servers);

        var cards = servers.Select(i => new ServerCard(i, StatOf(i)));
        cards = _sort switch
        {
            EServerSort.Fastest => cards.OrderBy(c => c.Delay > 0 ? 0 : (c.Delay == 0 ? 1 : 2)).ThenBy(c => c.Delay).ThenBy(c => c.Name, StringComparer.OrdinalIgnoreCase),
            EServerSort.Name => cards.OrderBy(c => c.Name, StringComparer.OrdinalIgnoreCase),
            EServerSort.Location => cards.OrderBy(c => c.CountryCode.Length == 0 ? 1 : 0).ThenBy(c => c.Country, StringComparer.OrdinalIgnoreCase).ThenBy(c => c.Name, StringComparer.OrdinalIgnoreCase),
            _ => cards.OrderByDescending(c => c.Bytes).ThenByDescending(c => c.Seconds).ThenByDescending(c => c.IsActive).ThenBy(c => c.Name, StringComparer.OrdinalIgnoreCase),
        };
        lstCards.ItemsSource = cards.ToList();
        emptyNote.IsVisible = items.Count == 0;
    }

    #region Subscriptions

    private bool _loadingSubs;
    private int _subLoads;
    private string _subsShown = "-";

    /// <summary>
    /// The subscriptions as cards, above the servers: each with where it comes from, how many servers it has now and
    /// how fresh they are. Read now and then: the numbers change when a subscription is fetched.
    /// </summary>
    private async void LoadSubs()
    {
        if (_loadingSubs || ViewModel is not { } vm || _subLoads++ % 3 != 0)
        {
            return;
        }
        _loadingSubs = true;
        try
        {
            var subs = vm.SubItems.Where(sub => !string.IsNullOrEmpty(sub.Id) && !string.IsNullOrEmpty(sub.Url)).ToList();
            var cards = new List<SubCard>();
            var now = ((DateTimeOffset)DateTime.Now).ToUnixTimeSeconds();
            foreach (var sub in subs)
            {
                var count = (await ConfigDbQuery.ProfileItemIndexes(sub.Id))?.Count ?? 0;
                var fresh = await ConfigDbQuery.GetSubItem(sub.Id) ?? sub;
                var age = fresh.UpdateTime > 0 ? now - fresh.UpdateTime : -1;
                var updated = age < 0 ? "not fetched yet"
                    : age < 90 ? "fetched just now"
                    : age < 3600 ? $"fetched {age / 60} min ago"
                    : age < 86400 ? $"fetched {age / 3600} h ago"
                    : $"fetched {age / 86400} d ago";
                var every = fresh.AutoUpdateInterval <= 0 ? "does not update by itself"
                    : fresh.AutoUpdateInterval % 60 == 0 ? $"updates every {fresh.AutoUpdateInterval / 60} h"
                    : $"updates every {fresh.AutoUpdateInterval} min";
                var isFeed = BuiltinFeed.IsFeed(sub);
                var host = isFeed ? "Built in: servers provided with the app"
                    : Uri.TryCreate(sub.Url, UriKind.Absolute, out var uri) ? uri.Host : sub.Url;
                cards.Add(new SubCard
                {
                    Sub = sub,
                    Name = string.IsNullOrWhiteSpace(fresh.Remarks) ? host : fresh.Remarks,
                    CanEdit = !isFeed,
                    Host = host,
                    Facts = $"{(count == 1 ? "1 server" : $"{count} servers")}, {updated}, {every}",
                });
            }
            var shown = string.Join(";", cards.Select(c => c.Sub.Id + c.Name + c.Facts));
            if (shown != _subsShown)
            {
                _subsShown = shown;
                lstSubs.ItemsSource = cards;
                subsBox.IsVisible = cards.Count > 0;
                txtServersLabel.IsVisible = chainsBox.IsVisible || subsBox.IsVisible;
            }
        }
        catch (Exception ex)
        {
            Logging.SaveLog(_tag, ex);
        }
        finally
        {
            _loadingSubs = false;
        }
    }

    private SubItem? PickSub(object? sender)
    {
        return sender is Control { DataContext: SubCard card } ? card.Sub : null;
    }

    private void SubUpdate_Click(object? sender, RoutedEventArgs e)
    {
        if (PickSub(sender) is { } sub)
        {
            _subLoads = 0;
            SubscriptionUpdateRequested?.Invoke(sub.Id);
        }
    }

    private void SubShow_Click(object? sender, RoutedEventArgs e)
    {
        if (PickSub(sender) is { } sub)
        {
            lstGroup.SelectedItem = sub;
        }
    }

    private void SubEdit_Click(object? sender, RoutedEventArgs e)
    {
        if (PickSub(sender) is { } sub && ViewModel is { } vm)
        {
            vm.SelectedSub = sub;
            ((System.Windows.Input.ICommand)vm.EditSubCmd).Execute(null);
            _subLoads = 0;
        }
    }

    private void SubRemove_Click(object? sender, RoutedEventArgs e)
    {
        if (PickSub(sender) is { } sub && ViewModel is { } vm)
        {
            vm.SelectedSub = sub;
            ((System.Windows.Input.ICommand)vm.DeleteSubCmd).Execute(null);
            _subLoads = 0;
        }
    }

    #endregion Subscriptions

    #region Checking a site across the servers

    // The address the ordinary test asks for, kept while a site is being checked and put back afterwards
    private string? _testUrlBefore;

    /// <summary>
    /// Asks every server of the group to open the site, each through its own short-lived core, as the delay test
    /// does with its usual address. The cards then say which servers open it, and are ordered fastest first.
    /// </summary>
    private async Task CheckSiteAsync()
    {
        if (ViewModel is not { } vm)
        {
            return;
        }
        var text = (txtSite.Text ?? string.Empty).Trim();
        if (text.Length == 0)
        {
            txtSiteResult.Text = "Type the site's address, for example reddit.com.";
            return;
        }
        if (!text.Contains("://"))
        {
            text = "https://" + text;
        }
        if (!Uri.TryCreate(text, UriKind.Absolute, out var uri) || uri.Scheme is not ("http" or "https") || uri.Host.Length == 0)
        {
            txtSiteResult.Text = "That is not a site address. Try something like reddit.com.";
            return;
        }

        _testUrlBefore ??= _config.SpeedTestItem.SpeedPingTestUrl;
        _config.SpeedTestItem.SpeedPingTestUrl = uri.ToString();
        ServerCard.SiteName = uri.Host;
        // What the last test found says nothing about this site
        foreach (var item in vm.ProfileItems)
        {
            item.Delay = 0;
            item.DelayVal = string.Empty;
        }
        cmbSort.SelectedIndex = 1;
        txtSiteResult.Text = $"Asking every server to open {uri.Host}.";
        BuildCards(true);
        await vm.ServerSpeedtest(ESpeedActionType.FastRealping);
    }

    /// <summary>Back to the ordinary test: its address is put back, and the servers are tested with it again.</summary>
    private async Task EndSiteCheckAsync()
    {
        siteBar.IsVisible = false;
        if (_testUrlBefore == null || ViewModel is not { } vm)
        {
            return;
        }
        _config.SpeedTestItem.SpeedPingTestUrl = _testUrlBefore;
        _testUrlBefore = null;
        ServerCard.SiteName = null;
        cmbSort.SelectedIndex = 0;
        txtSiteResult.Text = "Every server in this group is asked to open the site. The ones that can are listed first, fastest on top.";
        BuildCards(true);
        await vm.ServerSpeedtest(ESpeedActionType.FastRealping);
    }

    /// <summary>What the check has found so far, in a line.</summary>
    private void PaintSite(List<ProfileItemModel> servers)
    {
        if (ServerCard.SiteName is not { } site)
        {
            return;
        }
        var plain = servers.Where(s => !s.ConfigType.IsComplexType()).ToList();
        var open = plain.Count(s => s.Delay > 0);
        var closed = plain.Count(s => s.Delay < 0);
        var waiting = plain.Count - open - closed;
        var best = plain.Where(s => s.Delay > 0).OrderBy(s => s.Delay).FirstOrDefault();
        txtSiteResult.Text = waiting > 0
            ? $"{open} of {plain.Count} open {site} so far, {waiting} still being asked."
            : open == 0
                ? $"None of the {plain.Count} servers opens {site}."
                : $"{open} of {plain.Count} open {site}. Fastest: {best!.Remarks}, {best.Delay} ms. Click its card to use it.";
    }

    #endregion Checking a site across the servers

    // The hops of each chain, by the chain's id: read from the settings now and then, since the list of servers
    // carries the chains but not what is in them
    private Dictionary<string, List<(string Id, string Name)>> _chainHops = new();
    private bool _loadingChains;
    private int _chainLoads;

    private async void LoadChainHops(List<ProfileItemModel> chains)
    {
        if (_loadingChains || chains.Count == 0)
        {
            return;
        }
        // Every chain that is not known yet at once; all of them again every few seconds, for edits made elsewhere
        var unknown = chains.Any(c => !_chainHops.ContainsKey(c.IndexId ?? string.Empty));
        if (!unknown && _chainLoads++ % 4 != 0)
        {
            return;
        }
        _loadingChains = true;
        try
        {
            var profiles = await ConfigDbQuery.GetProfileItemsByIndexIdsAsMap(chains.Select(c => c.IndexId));
            var loaded = new Dictionary<string, List<(string Id, string Name)>>();
            foreach (var chain in chains)
            {
                if (!profiles.TryGetValue(chain.IndexId, out var profile))
                {
                    continue;
                }
                var ids = Utils.String2List(profile.GetProtocolExtra().ChildItems) ?? [];
                var children = await ConfigDbQuery.GetProfileItemsOrderedByIndexIds(ids);
                loaded[chain.IndexId] = children
                    .Select(child => (child.IndexId, string.IsNullOrWhiteSpace(child.Remarks) ? (child.Address ?? "Server") : child.Remarks))
                    .ToList();
            }
            _chainHops = loaded;
        }
        catch (Exception ex)
        {
            Logging.SaveLog(_tag, ex);
        }
        finally
        {
            _loadingChains = false;
        }
        BuildCards(false);
    }

    private ProfileItemModel? PickChain(object? sender)
    {
        if (sender is Control { DataContext: ChainCard chain } && ViewModel is { } vm)
        {
            vm.SelectedProfile = chain.Card.Item;
            vm.SelectedProfiles = new List<ProfileItemModel> { chain.Card.Item };
            return chain.Card.Item;
        }
        return null;
    }

    private async void Chain_PointerPressed(object? sender, PointerPressedEventArgs e)
    {
        if (sender is Control card && e.GetCurrentPoint(card).Properties.IsLeftButtonPressed
            && PickChain(sender) is { IsActive: false } item)
        {
            await ViewModel!.SetDefaultServer(item.IndexId);
            BuildCards(true);
        }
    }

    private async void ChainUse_Click(object? sender, RoutedEventArgs e)
    {
        if (PickChain(sender) is { } item)
        {
            await ViewModel!.SetDefaultServer(item.IndexId);
            BuildCards(true);
        }
    }

    private async void ChainEdit_Click(object? sender, RoutedEventArgs e)
    {
        if (PickChain(sender) != null)
        {
            await ViewModel!.EditServerAsync();
            _chainHops = new();
            BuildCards(true);
        }
    }

    private async void ChainRemove_Click(object? sender, RoutedEventArgs e)
    {
        if (PickChain(sender) != null)
        {
            await ViewModel!.RemoveServerAsync();
            BuildCards(true);
        }
    }

    // The servers seen so far, and the group they were seen in: what is new since is tested by itself
    private HashSet<string>? _knownServers;
    private string _knownGroup = string.Empty;
    private bool _testingNew;

    /// <summary>
    /// A server that was just added is tested at once: its delay, and with it its exit address and country, so its
    /// card says where it is and whether it works without the user asking. Only what is new in the group being
    /// looked at counts; opening another group, or the first look after starting, tests nothing by itself.
    /// </summary>
    private async void TestNewServers(List<ProfileItemModel> items)
    {
        try
        {
            var ids = items.Select(i => i.IndexId).Where(id => !string.IsNullOrEmpty(id)).ToHashSet();
            var group = _config.SubIndexId ?? string.Empty;
            if (_knownServers == null || group != _knownGroup)
            {
                _knownServers ??= [];
                _knownServers.UnionWith(ids);
                _knownGroup = group;
                return;
            }
            var fresh = items
                .Where(i => !string.IsNullOrEmpty(i.IndexId) && !_knownServers.Contains(i.IndexId) && i.Delay == 0 && !i.ConfigType.IsComplexType())
                .Take(30)
                .ToList();
            _knownServers.UnionWith(ids);
            if (fresh.Count == 0 || _testingNew || ViewModel is not { } vm)
            {
                return;
            }

            _testingNew = true;
            try
            {
                // A moment for the list to settle after the import
                await Task.Delay(700);
                var selected = vm.SelectedProfiles;
                vm.SelectedProfiles = fresh;
                await vm.ServerSpeedtest(ESpeedActionType.Realping);
                vm.SelectedProfiles = selected;
            }
            finally
            {
                _testingNew = false;
            }
        }
        catch (Exception ex)
        {
            Logging.SaveLog(_tag, ex);
        }
    }

    /// <summary>The server of the card a button sits on, made the selected one, as the commands expect.</summary>
    private ProfileItemModel? PickCard(object? sender)
    {
        if (sender is Control { DataContext: ServerCard card } && ViewModel is { } vm)
        {
            vm.SelectedProfile = card.Item;
            vm.SelectedProfiles = new List<ProfileItemModel> { card.Item };
            return card.Item;
        }
        return null;
    }

    /// <summary>
    /// A click anywhere on a card (its buttons aside, which take their own clicks) makes its server the one in use.
    /// While connected the core reloads with it, so the connection moves to the new server by itself.
    /// </summary>
    private async void Card_PointerPressed(object? sender, PointerPressedEventArgs e)
    {
        if (sender is not Control card || !e.GetCurrentPoint(card).Properties.IsLeftButtonPressed)
        {
            return;
        }
        if (PickCard(sender) is { } item && !item.IsActive)
        {
            await ViewModel!.SetDefaultServer(item.IndexId);
            BuildCards(true);
        }
    }

    private async void CardUse_Click(object? sender, RoutedEventArgs e)
    {
        if (PickCard(sender) is { } item)
        {
            await ViewModel!.SetDefaultServer(item.IndexId);
            BuildCards(true);
        }
    }

    private async void CardTest_Click(object? sender, RoutedEventArgs e)
    {
        if (PickCard(sender) != null)
        {
            await ViewModel!.ServerSpeedtest(ESpeedActionType.Realping);
        }
    }

    private async void CardEdit_Click(object? sender, RoutedEventArgs e)
    {
        if (PickCard(sender) != null)
        {
            await ViewModel!.EditServerAsync();
            BuildCards(true);
        }
    }

    private void CardMore_Click(object? sender, RoutedEventArgs e)
    {
        if (sender is not Button button || PickCard(sender) == null || ViewModel is not { } vm)
        {
            return;
        }
        var flyout = new MenuFlyout();
        void Add(string header, Func<Task> run)
        {
            var item = new MenuItem { Header = header };
            item.Click += async (_, _) =>
            {
                // The menu closes first and the selection may have moved; pick the card's server again.
                PickCard(button);
                await run();
                BuildCards(true);
            };
            flyout.Items.Add(item);
        }
        Add("Share (link and QR code)", vm.ShareServerAsync);
        Add("Copy the link", () => vm.Export2ShareUrlAsync(false));
        Add("Test speed", () => vm.ServerSpeedtest(ESpeedActionType.Mixedtest));
        Add("Duplicate", () =>
        {
            ((System.Windows.Input.ICommand)vm.CopyServerCmd).Execute(null);
            return Task.CompletedTask;
        });
        Add("Move to the top of the table", () => vm.MoveServer(EMove.Top));
        Add("Remove", vm.RemoveServerAsync);
        flyout.ShowAt(button);
    }

    #endregion v2pher: cards

    public ProfilesView()
    {
        InitializeComponent();

        _config = ConfigTextHandler.Config;

        menuSelectAll.Click += menuSelectAll_Click;
        btnAutofitColumnWidth.Click += BtnAutofitColumnWidth_Click;
        txtServerFilter.KeyDown += TxtServerFilter_KeyDown;
        lstProfiles.KeyDown += LstProfiles_KeyDown;
        lstProfiles.SelectionChanged += lstProfiles_SelectionChanged;
        lstProfiles.DoubleTapped += LstProfiles_DoubleTapped;
        lstProfiles.Sorting += LstProfiles_Sorting;
        SetupColumnHeaderContextMenu();
        InitCards();

        this.WhenActivated(disposables =>
        {
            this.OneWayBind(ViewModel, vm => vm.ProfileItems, v => v.lstProfiles.ItemsSource).DisposeWith(disposables);
            this.Bind(ViewModel, vm => vm.SelectedProfile, v => v.lstProfiles.SelectedItem).DisposeWith(disposables);

            // this.OneWayBind(ViewModel, vm => vm.SubItems, v => v.lstGroup.ItemsSource).DisposeWith(disposables);
            this.Bind(ViewModel, vm => vm.SelectedSub, v => v.lstGroup.SelectedItem).DisposeWith(disposables);
            this.Bind(ViewModel, vm => vm.ServerFilter, v => v.txtServerFilter.Text).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddSubCmd, v => v.btnAddSub).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.EditSubCmd, v => v.btnEditSub).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.EditSubCmd, v => v.menuSubEdit).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddSubCmd, v => v.menuSubAdd).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.DeleteSubCmd, v => v.menuSubDelete).DisposeWith(disposables);

            //servers delete
            this.BindCommand(ViewModel, vm => vm.EditServerCmd, v => v.menuEditServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.RemoveServerCmd, v => v.menuRemoveServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.RemoveDuplicateServerCmd, v => v.menuRemoveDuplicateServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.CopyServerCmd, v => v.menuCopyServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.SetDefaultServerCmd, v => v.menuSetDefaultServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.ShareServerCmd, v => v.menuShareServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.GenGroupAllServerCmd, v => v.menuGenGroupAllServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.GenGroupRegionServerCmd, v => v.menuGenGroupRegionServer).DisposeWith(disposables);

            //servers move
            //this.OneWayBind(ViewModel, vm => vm.SubItems, v => v.cmbMoveToGroup.ItemsSource).DisposeWith(disposables);
            //this.Bind(ViewModel, vm => vm.SelectedMoveToGroup, v => v.cmbMoveToGroup.SelectedItem).DisposeWith(disposables);

            this.BindCommand(ViewModel, vm => vm.MoveTopCmd, v => v.menuMoveTop).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.MoveUpCmd, v => v.menuMoveUp).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.MoveDownCmd, v => v.menuMoveDown).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.MoveBottomCmd, v => v.menuMoveBottom).DisposeWith(disposables);

            //servers ping
            this.BindCommand(ViewModel, vm => vm.MixedTestServerCmd, v => v.menuMixedTestServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.TcpingServerCmd, v => v.menuTcpingServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.RealPingServerCmd, v => v.menuRealPingServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.UdpTestServerCmd, v => v.menuUdpTestServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.SpeedServerCmd, v => v.menuSpeedServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.SortServerResultCmd, v => v.menuSortServerResult).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.RemoveInvalidServerResultCmd, v => v.menuRemoveInvalidServerResult).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.FastRealPingCmd, v => v.btnFastRealPing).DisposeWith(disposables);

            //servers export
            this.BindCommand(ViewModel, vm => vm.Export2ClientConfigCmd, v => v.menuExport2ClientConfig).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.Export2ClientConfigClipboardCmd, v => v.menuExport2ClientConfigClipboard).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.Export2ShareUrlCmd, v => v.menuExport2ShareUrl).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.Export2ShareUrlBase64Cmd, v => v.menuExport2ShareUrlBase64).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.Export2InnerUriCmd, v => v.menuExport2InnerUri).DisposeWith(disposables);

            if (_config.UiItem.EnableDragDropSort && !_isDndRegistered)
            {
                lstProfiles.CanUserReorderRows = true;
                lstProfiles.RowDragHandle = DataGridRowDragHandle.RowHeaderAndRow;
                lstProfiles.RowDragHandleVisible = true;
                var rowDragDropOptions = new DataGridRowDragDropOptions()
                {
                    AllowedEffects = DragDropEffects.Move,
                    DragSelectedRows = true,
                    SuppressSelectionDragFromDragHandle = true,
                };
                lstProfiles.RowDragDropOptions = rowDragDropOptions;
                lstProfiles.RowDropHandler = new ProfileRowDropHandler(ViewModel);
                _isDndRegistered = true;
            }

            ViewModel.ShowYesNoInteraction.RegisterHandler(async interaction =>
            {
                var message = interaction.Input;
                var result = await UI.ShowYesNo(message);
                interaction.SetOutput(result == ButtonResult.Yes);
            }).DisposeWith(disposables);

            ViewModel.SaveFileDialogInteraction.RegisterHandler(async interaction =>
            {
                var viewModel = ViewModel;
                if (viewModel is null)
                {
                    interaction.SetOutput(false);
                    return;
                }
                var profileItem = interaction.Input;
                var fileName = await UI.SaveFileDialog("");
                if (fileName.IsNullOrEmpty())
                {
                    interaction.SetOutput(false);
                    return;
                }
                await viewModel.Export2ClientConfigResult(fileName, profileItem);
                interaction.SetOutput(true);
            }).DisposeWith(disposables);

            ViewModel.SetClipboardDataInteraction.RegisterHandler(async interaction =>
            {
                var strData = interaction.Input;
                await AvaUtils.SetClipboardData(this, strData);
                interaction.SetOutput(RxVoid.Default);
            }).DisposeWith(disposables);

            ViewModel.ProfilesFocusInteraction.RegisterHandler(interaction =>
            {
                lstProfiles.Focus();
                interaction.SetOutput(RxVoid.Default);
            }).DisposeWith(disposables);

            ViewModel.ShareServerInteraction.RegisterHandler(async interaction =>
            {
                var url = interaction.Input;
                if (url.IsNullOrEmpty())
                {
                    interaction.SetOutput(RxVoid.Default);
                    return;
                }
                await ShareServer(url);
                interaction.SetOutput(RxVoid.Default);
            }).DisposeWith(disposables);

            ViewModel.DispatcherRefreshServersBizInteraction.RegisterHandler(interaction =>
            {
                Dispatcher.UIThread.Post(RefreshServersBiz, DispatcherPriority.Default);
                interaction.SetOutput(RxVoid.Default);
            }).DisposeWith(disposables);

            ViewModel.AdjustMainLvColWidthInteraction.RegisterHandler(interaction =>
            {
                //AutofitColumnWidth();
                interaction.SetOutput(RxVoid.Default);
            }).DisposeWith(disposables);

            AppEvents.AppExitRequested
              .AsObservable()
              .ObserveOn(RxSchedulers.MainThreadScheduler)
              .Subscribe(_ => StorageUI())
              .DisposeWith(disposables);
        });

        RestoreUI();
    }

    private async void LstProfiles_Sorting(object? sender, DataGridColumnEventArgs e)
    {
        e.Handled = true;

        if (ViewModel != null && e.Column?.Tag?.ToString() != null)
        {
            await ViewModel.SortServer(e.Column.Tag.ToString());
        }

        e.Handled = false;
    }

    #region Event

    public async Task ShareServer(string url)
    {
        if (url.IsNullOrEmpty())
        {
            return;
        }

        var dialog = new QrcodeView(url);
        await DialogHost.Show(dialog);
    }

    public void RefreshServersBiz()
    {
        if (lstProfiles.SelectedIndex >= 0)
        {
            lstProfiles.ScrollIntoView(lstProfiles.SelectedItem, null);
        }
    }

    private void lstProfiles_SelectionChanged(object? sender, SelectionChangedEventArgs e)
    {
        if (ViewModel != null)
        {
            ViewModel.SelectedProfiles = lstProfiles.SelectedItems.Cast<ProfileItemModel>().ToList();
        }
    }

    private void LstProfiles_DoubleTapped(object? sender, TappedEventArgs e)
    {
        var source = e.Source as Border;
        if (source?.Name == "HeaderBackground")
        {
            return;
        }

        if (_config.UiItem.DoubleClick2Activate)
        {
            ViewModel?.SetDefaultServer();
        }
        else
        {
            ViewModel?.EditServerAsync();
        }
    }

    //private void LstProfiles_ColumnHeader_Click(object? sender, RoutedEventArgs e)
    //{
    //    var colHeader = sender as DataGridColumnHeader;
    //    if (colHeader == null || colHeader.TabIndex < 0 || colHeader.Column == null)
    //    {
    //        return;
    //    }

    //    var colName = ((MyDGTextColumn)colHeader.Column).ExName;
    //    ViewModel?.SortServer(colName);
    //}

    private void menuSelectAll_Click(object? sender, RoutedEventArgs e)
    {
        lstProfiles.SelectAll();
    }

    private void LstProfiles_KeyDown(object? sender, KeyEventArgs e)
    {
        if (e.KeyModifiers is KeyModifiers.Control or KeyModifiers.Meta)
        {
            switch (e.Key)
            {
                case Key.A:
                    menuSelectAll_Click(null, null);
                    break;

                case Key.C:
                    ViewModel?.Export2ShareUrlAsync(false);
                    break;

                case Key.D:
                    ViewModel?.EditServerAsync();
                    break;

                case Key.F:
                    ViewModel?.ShareServerAsync();
                    break;

                case Key.O:
                    ViewModel?.ServerSpeedtest(ESpeedActionType.Tcping);
                    break;

                case Key.R:
                    ViewModel?.ServerSpeedtest(ESpeedActionType.Realping);
                    break;

                case Key.T:
                    ViewModel?.ServerSpeedtest(ESpeedActionType.Speedtest);
                    break;

                case Key.E:
                    ViewModel?.ServerSpeedtest(ESpeedActionType.Mixedtest);
                    break;
            }
        }
        else
        {
            switch (e.Key)
            {
                case Key.Enter:
                    //case Key.Return:
                    ViewModel?.SetDefaultServer();
                    break;

                case Key.Delete:
                case Key.Back:
                    ViewModel?.RemoveServerAsync();
                    break;

                case Key.T:
                    ViewModel?.MoveServer(EMove.Top);
                    break;

                case Key.U:
                    ViewModel?.MoveServer(EMove.Up);
                    break;

                case Key.D:
                    ViewModel?.MoveServer(EMove.Down);
                    break;

                case Key.B:
                    ViewModel?.MoveServer(EMove.Bottom);
                    break;

                case Key.Escape:
                    ViewModel?.ServerSpeedtestStop();
                    break;
            }
        }
    }

    private void BtnAutofitColumnWidth_Click(object? sender, RoutedEventArgs e)
    {
        AutofitColumnWidth();
    }

    private void AutofitColumnWidth()
    {
        try
        {
            //First scroll horizontally to the initial position to avoid the control crash bug
            if (lstProfiles.SelectedIndex >= 0)
            {
                lstProfiles.ScrollIntoView(lstProfiles.SelectedItem, lstProfiles.Columns[0]);
            }
            else
            {
                var model = lstProfiles.ItemsSource.Cast<ProfileItemModel>();
                if (model.Any())
                {
                    lstProfiles.ScrollIntoView(model.First(), lstProfiles.Columns[0]);
                }
                else
                {
                    return;
                }
            }

            foreach (var it in lstProfiles.Columns)
            {
                it.Width = new DataGridLength(1, DataGridLengthUnitType.Auto);
            }
        }
        catch (Exception ex)
        {
            Logging.SaveLog(_tag, ex);
        }
    }

    private void TxtServerFilter_KeyDown(object? sender, KeyEventArgs e)
    {
        if (e.Key is Key.Enter or Key.Return)
        {
            ViewModel?.RefreshServers();
        }
    }

    #endregion Event

    #region UI

    private void RestoreUI()
    {
        try
        {
            var lvColumnItem = _config.UiItem.MainColumnItem.OrderBy(t => t.Index).ToList();
            var displayIndex = 0;
            foreach (var item in lvColumnItem)
            {
                foreach (var item2 in lstProfiles.Columns)
                {
                    if (item2.Tag == null)
                    {
                        continue;
                    }
                    if (item2.Tag.Equals(item.Name))
                    {
                        if (item.Width < 0)
                        {
                            item2.IsVisible = false;
                        }
                        else
                        {
                            item2.Width = new DataGridLength(item.Width, DataGridLengthUnitType.Pixel);
                            item2.DisplayIndex = displayIndex++;
                        }
                        if (item.Name.StartsWith("to", StringComparison.CurrentCultureIgnoreCase))
                        {
                            item2.IsVisible = _config.GuiItem.EnableStatistics;
                        }
                        if (item.Name.Equals("IpInfo", StringComparison.CurrentCultureIgnoreCase))
                        {
                            item2.IsVisible = _config.SpeedTestItem.IPAPIUrl.IsNotEmpty() && !_config.UiItem.HideColumnIpInfo;
                        }
                    }
                }
            }
            lstProfiles.FrozenColumnCount = _config.UiItem.FrozenColumnCount ?? 0;
        }
        catch (Exception ex)
        {
            Logging.SaveLog(_tag, ex);
        }
    }

    private async void CopyIpInfo_Click(object? sender, RoutedEventArgs e)
    {
        try
        {
            if (sender is MenuItem { CommandParameter: string text } && !text.IsNullOrEmpty())
            {
                await AvaUtils.SetClipboardData(this, text);
            }
        }
        catch
        {
            // Ignore
        }
    }

    private void StorageUI()
    {
        try
        {
            _config.UiItem.FrozenColumnCount = lstProfiles.FrozenColumnCount;
            List<ColumnItem> lvColumnItem = [];
            foreach (var item2 in lstProfiles.Columns)
            {
                if (item2.Tag == null)
                {
                    continue;
                }
                lvColumnItem.Add(new()
                {
                    Name = (string)item2.Tag,
                    Width = (int)(item2.IsVisible == true ? item2.ActualWidth : -1),
                    Index = item2.DisplayIndex
                });
            }
            _config.UiItem.MainColumnItem = lvColumnItem;
        }
        catch (Exception ex)
        {
            Logging.SaveLog(_tag, ex);
        }
    }

    private void SetupColumnHeaderContextMenu()
    {
        lstProfiles.AddHandler(PointerPressedEvent, (sender, e) =>
        {
            if (e.GetCurrentPoint(lstProfiles).Properties.IsRightButtonPressed)
            {
                var header = (e.Source as Visual)?.FindAncestorOfType<DataGridColumnHeader>();
                if (header?.OwningColumn != null)
                {
                    e.Handled = true;
                    ShowColumnHeaderContextMenu(header, header.OwningColumn);
                }
            }
        }, RoutingStrategies.Tunnel);
    }

    private void ShowColumnHeaderContextMenu(DataGridColumnHeader header, DataGridColumn column)
    {
        var menu = new ContextMenu();
        var colTitle = column.Header?.ToString() ?? string.Empty;

        var visibleColumns = lstProfiles.Columns
            .Where(c => c.IsVisible)
            .OrderBy(c => c.DisplayIndex < 0 ? int.MaxValue : c.DisplayIndex)

            .ToList();
        var targetIndex = visibleColumns.IndexOf(column);
        var targetCount = targetIndex >= 0 ? targetIndex + 1 : 0;

        var autofitColumnWidthColumn = new MenuItem
        {
            Header = ResUI.menuProfileAutofitColumnWidth,
        };
        autofitColumnWidthColumn.Click += (s, ev) =>
        {
            AutofitColumnWidth();
        };

        var hideColumn = new MenuItem
        {
            Header = ResUI.menuHideThisColumn,
            IsEnabled = column.IsVisible,
        };
        hideColumn.Click += (s, ev) =>
        {
            column.IsVisible = false;
        };

        var showColumns = new MenuItem
        {
            Header = ResUI.menuShowColumns,
        };
        var dgColumnLst = lstProfiles.Columns.OrderBy(c => c.DisplayIndex < 0 ? int.MaxValue : c.DisplayIndex).ToList();
        foreach (var col in dgColumnLst)
        {
            var columnItem = new MenuItem
            {
                Header = col.Header,
                IsChecked = col.IsVisible,
                IsEnabled = col.CanUserHide,
                Padding = new Thickness(6, 2),
                StaysOpenOnClick = true,
                ToggleType = MenuItemToggleType.CheckBox,
            };
            columnItem.Click += (_, _) => col.IsVisible = columnItem.IsChecked;
            showColumns.Items.Add(columnItem);
        }

        var freezeToHereStr = ResUI.menuFreezeToThisColumn;
        if (!string.IsNullOrEmpty(colTitle))
        {
            freezeToHereStr += $" ({colTitle})";
        }
        var freezeToHere = new MenuItem
        {
            Header = freezeToHereStr,
            IsEnabled = targetCount > 0,
        };
        freezeToHere.Click += (s, ev) =>
        {
            lstProfiles.FrozenColumnCount = targetCount;
        };

        var unfreezeAll = new MenuItem
        {
            Header = ResUI.menuUnfreezeAllColumns,
            IsEnabled = lstProfiles.FrozenColumnCount > 0,
        };
        unfreezeAll.Click += (s, ev) =>
        {
            lstProfiles.FrozenColumnCount = 0;
        };

        var statusItemStr = string.Format(ResUI.menuCurrentlyFrozenColumns, lstProfiles.FrozenColumnCount);
        var statusItem = new MenuItem
        {
            Header = statusItemStr,
            IsEnabled = false,
        };

        menu.Items.Add(autofitColumnWidthColumn);
        menu.Items.Add(new Separator());
        menu.Items.Add(hideColumn);
        menu.Items.Add(showColumns);
        menu.Items.Add(new Separator());
        menu.Items.Add(freezeToHere);
        menu.Items.Add(unfreezeAll);
        menu.Items.Add(new Separator());
        menu.Items.Add(statusItem);

        header.ContextMenu = menu;
        menu.Open(header);
    }

    #endregion UI

    private sealed class ProfileRowDropHandler(ProfilesViewModel viewModel) : IDataGridRowDropHandler
    {
        private readonly DataGridRowReorderHandler _reorderHandler = new();

        public bool Validate(DataGridRowDropEventArgs args)
        {
            ArgumentNullException.ThrowIfNull(args);
            return _reorderHandler.Validate(args);
        }

        public bool Execute(DataGridRowDropEventArgs args)
        {
            ArgumentNullException.ThrowIfNull(args);

            if (!_reorderHandler.Execute(args))
            {
                return false;
            }

            if (viewModel?.ProfileItems != null)
            {
                for (var index = 0; index < viewModel.ProfileItems.Count; index++)
                {
                    var item = viewModel.ProfileItems[index];
                    var sort = (index + 1) * 10;
                    item.Sort = sort;
                    ProfileExManager.Instance.SetSort(item.IndexId, sort);
                }
            }

            return true;
        }
    }
}
