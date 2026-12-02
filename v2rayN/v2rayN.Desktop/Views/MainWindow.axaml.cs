using Avalonia.Animation;
using Avalonia.Animation.Easings;
using Avalonia.Controls.Notifications;
using Avalonia.Controls.Primitives;
using Avalonia.Layout;
using Avalonia.Media.Transformation;
using DialogHostAvalonia;
using v2rayN.Desktop.Base;
using v2rayN.Desktop.Common;
using v2rayN.Desktop.Manager;

namespace v2rayN.Desktop.Views;

public partial class MainWindow : WindowBase<MainWindowViewModel>
{
    private static Config _config;
    private readonly WindowNotificationManager? _manager;
    private CheckUpdateView? _checkUpdateView;
    private BackupAndRestoreView? _backupAndRestoreView;
    private bool _blCloseByUser = false;

    private MsgView? _msgView;
    private ProfilesView? _profilesView;
    private ClashConnectionsView? _clashConnectionsView;
    private ClashProxiesView? _clashProxiesView;

    public MainWindow()
    {
        InitializeComponent();

        _config = ConfigTextHandler.Config;
        _manager = new WindowNotificationManager(TopLevel.GetTopLevel(this)) { MaxItems = 3, Position = NotificationPosition.BottomRight };

        KeyDown += MainWindow_KeyDown;
        menuSettingsSetUWP.Click += MenuSettingsSetUWP_Click;
        menuPromotion.Click += MenuPromotion_Click;
        menuDonate.Click += MenuDonate_Click;
        menuCheckUpdate.Click += MenuCheckUpdate_Click;
        btnNewUpdate.Click += MenuCheckUpdate_Click;
        menuBackupAndRestore.Click += MenuBackupAndRestore_Click;
        menuClose.Click += MenuClose_Click;
        WireAccountGate();

        conTheme.Content ??= new ThemeSettingView();

        // v2pher: the pages of the new shell
        btnNavHome.Click += (_, _) => ShowPage(EPage.Home);
        btnNavServers.Click += (_, _) => ShowPage(EPage.Servers);
        btnNavExcluded.Click += (_, _) => ShowPage(EPage.Excluded);
        btnNavRouting.Click += (_, _) => ShowPage(EPage.Routing);
        btnNavLogs.Click += (_, _) => ShowPage(EPage.Logs);
        menuAddSshServer.Click += async (_, _) => await AddQuickAsync(QuickServerViewModel.KindSsh);
        menuAddMasterDnsServer.Click += async (_, _) => await AddQuickAsync(TunnelHelperManager.MasterDns);
        menuAddDnsttServer.Click += async (_, _) => await AddQuickAsync(TunnelHelperManager.Dnstt);
        menuRoutingSetting.Click += (_, _) => ShowPage(EPage.Routing);
        menuExcludedApps.Click += (_, _) => ShowPage(EPage.Excluded);
        InitPages();
        Loaded += (_, _) => InitHome();

        this.WhenActivated(disposables =>
        {
            //servers
            this.BindCommand(ViewModel, vm => vm.AddVmessServerCmd, v => v.menuAddVmessServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddVlessServerCmd, v => v.menuAddVlessServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddShadowsocksServerCmd, v => v.menuAddShadowsocksServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddSocksServerCmd, v => v.menuAddSocksServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddHttpServerCmd, v => v.menuAddHttpServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddTrojanServerCmd, v => v.menuAddTrojanServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddHysteria2ServerCmd, v => v.menuAddHysteria2Server).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddTuicServerCmd, v => v.menuAddTuicServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddWireguardServerCmd, v => v.menuAddWireguardServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddAnytlsServerCmd, v => v.menuAddAnytlsServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddNaiveServerCmd, v => v.menuAddNaiveServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddMasqueServerCmd, v => v.menuAddMasqueServer).DisposeWith(disposables);
            // PattN: "Add Aether config manually" (design 3.5)
            this.BindCommand(ViewModel, vm => vm.AddAetherServerCmd, v => v.menuAddAetherServer).DisposeWith(disposables);
            // PattN: the WARP keys window (design 3.4)
            this.BindCommand(ViewModel, vm => vm.AetherKeysCmd, v => v.menuAetherKeys).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddCustomServerCmd, v => v.menuAddCustomServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddCustomOutboundServerCmd, v => v.menuAddCustomOutboundServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddPolicyGroupServerCmd, v => v.menuAddPolicyGroupServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddProxyChainServerCmd, v => v.menuAddProxyChainServer).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddServerViaClipboardCmd, v => v.menuAddServerViaClipboard).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddServerViaScanCmd, v => v.menuAddServerViaScan).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.AddServerViaImageCmd, v => v.menuAddServerViaImage).DisposeWith(disposables);

            //sub
            this.BindCommand(ViewModel, vm => vm.SubSettingCmd, v => v.menuSubSetting).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.SubUpdateCmd, v => v.menuSubUpdate).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.SubUpdateViaProxyCmd, v => v.menuSubUpdateViaProxy).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.SubGroupUpdateCmd, v => v.menuSubGroupUpdate).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.SubGroupUpdateViaProxyCmd, v => v.menuSubGroupUpdateViaProxy).DisposeWith(disposables);

            //setting
            this.BindCommand(ViewModel, vm => vm.OptionSettingCmd, v => v.menuOptionSetting).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.DNSSettingCmd, v => v.menuDNSSetting).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.FullConfigTemplateCmd, v => v.menuFullConfigTemplate).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.GlobalHotkeySettingCmd, v => v.menuGlobalHotkeySetting).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.RebootAsAdminCmd, v => v.menuRebootAsAdmin).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.ClearServerStatisticsCmd, v => v.menuClearServerStatistics).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.OpenTheFileLocationCmd, v => v.menuOpenTheFileLocation).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.RegionalPresetDefaultCmd, v => v.menuRegionalPresetsDefault).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.RegionalPresetRussiaCmd, v => v.menuRegionalPresetsRussia).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.RegionalPresetIranCmd, v => v.menuRegionalPresetsIran).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.RegionalPresetChinaCmd, v => v.menuRegionalPresetsChina).DisposeWith(disposables);

            this.BindCommand(ViewModel, vm => vm.ReloadCmd, v => v.menuReload).DisposeWith(disposables);
            this.OneWayBind(ViewModel, vm => vm.BlReloadEnabled, v => v.menuReload.IsEnabled).DisposeWith(disposables);
            this.OneWayBind(ViewModel, vm => vm.BlNewUpdate, v => v.btnNewUpdate.IsVisible).DisposeWith(disposables);

            this.OneWayBind(ViewModel, vm => vm.StatusBarViewModel, v => v.contentStatusBarView.Content).DisposeWith(disposables);

            var layoutBindings = new SingleReplaceableDisposable().DisposeWith(disposables);
            this.WhenAnyValue(v => v.ViewModel.MainGirdOrientation)
                .ObserveOn(RxSchedulers.MainThreadScheduler)
                .Subscribe(orientation =>
                {
                    UpdateLayout(orientation, layoutBindings);
                })
                .DisposeWith(disposables);

            ViewModel.ReadTextFromClipboardInteraction.RegisterHandler(async interaction =>
            {
                var result = await AvaUtils.GetClipboardData(this);
                interaction.SetOutput(result);
            }).DisposeWith(disposables);

            ViewModel.ScanScreenInteraction.RegisterHandler(async interaction =>
            {
                ShowHideWindow(false);
                await Task.Delay(200);
                var result = QRCodeAvaloniaUtils.CaptureScreen();
                ShowHideWindow(true);
                interaction.SetOutput(result);
            }).DisposeWith(disposables);

            ViewModel.BrowseImageFileInteraction.RegisterHandler(async interaction =>
            {
                var result = await UI.OpenFileDialog(null);
                interaction.SetOutput(result);
            }).DisposeWith(disposables);

            ViewModel.ShowHideWindowInteraction.RegisterHandler(interaction =>
            {
                ShowHideWindow(interaction.Input);
                interaction.SetOutput(RxVoid.Default);
            }).DisposeWith(disposables);

            AppEvents.SendSnackMsgRequested
              .AsObservable()
              .ObserveOn(RxSchedulers.MainThreadScheduler)
              .Subscribe(async content => await DelegateSnackMsg(content))
              .DisposeWith(disposables);

            AppEvents.AppExitRequested
              .AsObservable()
              .ObserveOn(RxSchedulers.MainThreadScheduler)
              .Subscribe(_ => StorageUI())
              .DisposeWith(disposables);

            AppEvents.ShutdownRequested
              .AsObservable()
              .ObserveOn(RxSchedulers.MainThreadScheduler)
              .Subscribe(Shutdown)
              .DisposeWith(disposables);
        });

        if (Utils.IsWindows())
        {
            Title = $"{Utils.GetVersion()} - {(Utils.IsAdministrator() ? ResUI.RunAsAdmin : ResUI.NotRunAsAdmin)}";

            if (!Design.IsDesignMode)
            {
                ThreadPool.RegisterWaitForSingleObject(Program.ProgramStarted, OnProgramStarted, null, -1, false);
                HotkeyManager.Instance.Init(_config, OnHotkeyHandler);
            }
        }
        else
        {
            Title = $"{Utils.GetVersion()}";
            menuAddServerViaScan.IsVisible = false;
        }

        if (_config.UiItem.AutoHideStartup && Utils.IsWindows())
        {
            WindowState = WindowState.Minimized;
        }

        AddHelpMenuItem();
    }

    #region Event

    private void OnProgramStarted(object state, bool timeout)
    {
        Dispatcher.UIThread.Post(() =>
                ShowHideWindow(true),
            DispatcherPriority.Default);
    }

    private async Task DelegateSnackMsg(string content)
    {
        _manager?.Show(new Avalonia.Controls.Notifications.Notification(null, content, NotificationType.Information));
        await Task.CompletedTask;
    }

    private void OnHotkeyHandler(EGlobalHotkey e)
    {
        switch (e)
        {
            case EGlobalHotkey.ShowForm:
                Dispatcher.UIThread.Post(() => ShowHideWindow(null));
                break;

            case EGlobalHotkey.SystemProxyClear:
            case EGlobalHotkey.SystemProxySet:
            case EGlobalHotkey.SystemProxyUnchanged:
            case EGlobalHotkey.SystemProxyPac:
                AppEvents.SysProxyChangeRequested.Publish((ESysProxyType)((int)e - 1));
                break;
        }
    }

    protected override async void OnClosing(WindowClosingEventArgs e)
    {
        if (_blCloseByUser)
        {
            return;
        }

        Logging.SaveLog("OnClosing -> " + e.CloseReason.ToString());

        switch (e.CloseReason)
        {
            case WindowCloseReason.OwnerWindowClosing or WindowCloseReason.WindowClosing:
                e.Cancel = true;
                ShowHideWindow(false);
                break;

            case WindowCloseReason.ApplicationShutdown or WindowCloseReason.OSShutdown:
                await AppManager.Instance.AppExitAsync(false);
                break;
        }

        base.OnClosing(e);
    }

    private async void MainWindow_KeyDown(object? sender, KeyEventArgs e)
    {
        if (e.KeyModifiers is KeyModifiers.Control or KeyModifiers.Meta)
        {
            switch (e.Key)
            {
                case Key.V:
                    await AddServerViaClipboardAsync();
                    break;

                case Key.S:
                    await ScanScreenTaskAsync();
                    break;
            }
        }
        else
        {
            if (e.Key == Key.F5)
            {
                ViewModel?.Reload();
            }
        }
    }

    private void MenuPromotion_Click(object? sender, RoutedEventArgs e)
    {
        // PattN: the menu opens PattN's Telegram channel; a t.me link takes no cache-busting ?t= query.
        ProcUtils.ProcessStart(Utils.Base64Decode(Global.PromotionUrl));
    }

    #region v2pher: pages

    private enum EPage
    {
        Home,
        Servers,
        Excluded,
        Routing,
        Logs,
    }

    #region The sign-in and update screen

    private bool _gateBusy;

    private void WireAccountGate()
    {
        var account = AccountManager.Instance;
        account.Changed += () => Dispatcher.UIThread.Post(PaintGate);
        account.StopConnection = () => Dispatcher.UIThread.InvokeAsync(async () =>
        {
            if (_homeView?.ViewModel is { } home)
            {
                await home.DisconnectIfOnAsync();
            }
            else
            {
                await CoreManager.Instance.CoreStop();
            }
        });
        gateSignIn.Click += async (_, _) => await GateSubmitAsync(false);
        gateRequest.Click += async (_, _) => await GateSubmitAsync(true);
        gatePass.KeyDown += async (_, e) =>
        {
            if (e.Key == Key.Enter)
            {
                await GateSubmitAsync(false);
            }
        };
        gateGet.Click += (_, _) => ProcUtils.ProcessStart(account.DownloadUrl);
        gateRetry.Click += async (_, _) =>
        {
            if (_gateBusy)
            {
                return;
            }
            _gateBusy = true;
            gateMessage.Text = "Checking.";
            await account.CheckAsync();
            _gateBusy = false;
            gateMessage.Text = account.State == EAccountState.UpdateRequired ? "This version is still too old." : string.Empty;
            PaintGate();
        };
        menuSignOut.Click += async (_, _) => await account.SignOutAsync();
        PaintGate();
    }

    /// <summary>The screen over the pages: sign in, or update, or nothing when the user is in.</summary>
    private void PaintGate()
    {
        var account = AccountManager.Instance;
        gate.IsVisible = !account.Allowed;
        menuSignOut.IsVisible = account.Allowed;
        menuSignOut.Header = account.Username.IsNullOrEmpty() ? "Sign out" : $"Sign out ({account.Username})";

        var update = account.State == EAccountState.UpdateRequired;
        gateForm.IsVisible = account.State == EAccountState.SignedOut;
        gateUpdate.IsVisible = update;
        gateNote.IsVisible = !update;
        gateRequest.IsVisible = account.SignupOpen;
        if (update)
        {
            gateTitle.Text = "Update v2pher to go on";
            gateSub.Text = $"This version ({BuiltinFeed.AppVersion}) can no longer be used. Version {account.RequiredVersion} or later is needed.";
        }
        else if (account.State == EAccountState.Checking)
        {
            gateTitle.Text = "v2pher";
            gateSub.Text = "Checking your account.";
        }
        else
        {
            gateTitle.Text = "Sign in to v2pher";
            gateSub.Text = account.SignupOpen
                ? "Use the username and password you were given, or choose a username and password and ask for an account."
                : "Use the username and password you were given.";
            if (!account.Message.IsNullOrEmpty() && !_gateBusy)
            {
                gateMessage.Text = account.Message;
            }
        }
        if (account.Allowed)
        {
            gateMessage.Text = string.Empty;
            gatePass.Text = string.Empty;
        }
    }

    private async Task GateSubmitAsync(bool request)
    {
        if (_gateBusy)
        {
            return;
        }
        var user = (gateUser.Text ?? string.Empty).Trim();
        var pass = gatePass.Text ?? string.Empty;
        if (user.Length < 3 || pass.Length == 0)
        {
            gateMessage.Text = "Type your username and password.";
            return;
        }
        if (request && pass.Length < 8)
        {
            gateMessage.Text = "Choose a password of 8 characters or more.";
            return;
        }
        _gateBusy = true;
        gateSignIn.IsEnabled = gateRequest.IsEnabled = false;
        gateMessage.Text = request ? "Sending your request." : "Signing in.";
        try
        {
            if (request)
            {
                var (_, message) = await AccountManager.Instance.RequestAccessAsync(user, pass);
                gateMessage.Text = message;
            }
            else
            {
                gateMessage.Text = await AccountManager.Instance.SignInAsync(user, pass) ?? string.Empty;
            }
        }
        catch (Exception ex)
        {
            Logging.SaveLog("Account gate", ex);
            gateMessage.Text = "Something went wrong. Try again.";
        }
        finally
        {
            _gateBusy = false;
            gateSignIn.IsEnabled = gateRequest.IsEnabled = true;
            PaintGate();
        }
    }

    #endregion The sign-in and update screen

    private HomeView? _homeView;
    private ExcludedAppsView? _excludedView;
    private RoutingView? _routingView;
    private EPage _page = EPage.Home;

    private (EPage Page, Control View, Button Nav)[] Pages =>
    [
        (EPage.Home, pageHome, btnNavHome),
        (EPage.Servers, pageServers, btnNavServers),
        (EPage.Excluded, pageExcluded, btnNavExcluded),
        (EPage.Routing, pageRouting, btnNavRouting),
        (EPage.Logs, pageLogs, btnNavLogs),
    ];

    /// <summary>A page that is not shown rests faded out and a little low, so that showing it fades and lifts it in.</summary>
    private void InitPages()
    {
        foreach (var (page, view, _) in Pages)
        {
            if (page != EPage.Home)
            {
                view.Opacity = 0;
                view.RenderTransform = TransformOperations.Parse("translateY(12px)");
            }
            view.Transitions =
            [
                new DoubleTransition { Property = OpacityProperty, Duration = TimeSpan.FromMilliseconds(220) },
                new TransformOperationsTransition { Property = RenderTransformProperty, Duration = TimeSpan.FromMilliseconds(320), Easing = new CubicEaseOut() },
            ];
        }
        statusBarHost.IsVisible = false;
    }

    private async Task AddQuickAsync(string kind)
    {
        if (ViewModel is { } vm)
        {
            await vm.AddQuickServerAsync(kind);
        }
    }

    private void InitHome()
    {
        if (_homeView == null)
        {
            try
            {
                _homeView = new HomeView { ViewModel = new HomeViewModel() };
                _homeView.OpenServersRequested += (_, _) => ShowPage(EPage.Servers);
                _homeView.OpenExcludedAppsRequested += (_, _) => ShowPage(EPage.Excluded);
                _homeView.OpenChainRequested += (_, _) => ((System.Windows.Input.ICommand?)ViewModel?.AddProxyChainServerCmd)?.Execute(null);
                // A route changed on Home (a hop added or removed): the list of servers and the core follow
                _homeView.ViewModel.AskSudoPassword = async () =>
                {
                    // The same dialog v2rayN shows; it only closes with a password that sudo accepted
                    var answer = await DialogHost.Show(new SudoPasswordInputView());
                    var password = answer?.ToString();
                    if (password.IsNullOrEmpty())
                    {
                        return false;
                    }
                    AppManager.Instance.LinuxSudoPwd = password;
                    return true;
                };
                _homeView.ViewModel.RefreshServerList = async () =>
                {
                    if (ViewModel?.ProfilesViewModel is { } profiles)
                    {
                        await profiles.RefreshServers();
                    }
                };
                _homeView.ViewModel.ApplyRoute = async () =>
                {
                    if (ViewModel is { } main)
                    {
                        await main.ProfilesViewModel.RefreshServers();
                        await main.Reload();
                    }
                };
                // A new server made from Home's hop list: its editor opens, and its id comes back once it is saved
                _homeView.AddNewServer = async (type, quickKind) =>
                {
                    if (ViewModel is not { } main)
                    {
                        return null;
                    }
                    var before = (await ConfigDbQuery.ProfileItems(string.Empty) ?? []).Select(p => p.IndexId).ToHashSet();
                    if (quickKind != null)
                    {
                        await main.AddQuickServerAsync(quickKind);
                    }
                    else
                    {
                        await main.AddServerAsync(type);
                    }
                    var after = await ConfigDbQuery.ProfileItems(string.Empty) ?? [];
                    return after.FirstOrDefault(p => !before.Contains(p.IndexId))?.IndexId;
                };
                // The globe marks where the user's servers are; a server picked there is used and connected through
                _homeView.Servers = () => ViewModel?.ProfilesViewModel?.ProfileItems.ToList() ?? [];
                _homeView.ServerPicked += async server =>
                {
                    try
                    {
                        if (ViewModel?.ProfilesViewModel is { } profiles)
                        {
                            await profiles.SetDefaultServer(server.IndexId);
                        }
                        if (_homeView?.ViewModel is { State: EHomeState.Off or EHomeState.Failed } home)
                        {
                            await home.ToggleAsync();
                        }
                    }
                    catch (Exception ex)
                    {
                        Logging.SaveLog("ServerPicked", ex);
                    }
                };
                pageHome.Content = _homeView;
                _homeView.ViewModel.PropertyChanged += (_, e) =>
                {
                    if (e.PropertyName is nameof(HomeViewModel.State) or nameof(HomeViewModel.LeakFound))
                    {
                        Dispatcher.UIThread.Post(RefreshStatusIcon);
                    }
                };
                RefreshStatusIcon();
            }
            catch (Exception ex)
            {
                Logging.SaveLog("HomeView", ex);
            }
        }
        ShowPage(_homeView != null ? EPage.Home : EPage.Servers);
    }

    /// <summary>
    /// The icon in the title bar, the taskbar and the tray: red while connected, blue while not, yellow when the
    /// connection needs a look (it failed, or a leak was found).
    /// </summary>
    private void RefreshStatusIcon()
    {
        try
        {
            if (_homeView?.ViewModel is not { } vm)
            {
                return;
            }
            AvaUtils.StatusIcon = vm.State switch
            {
                EHomeState.On => vm.LeakFound ? AvaUtils.EStatusIcon.Attention : AvaUtils.EStatusIcon.On,
                EHomeState.Failed => AvaUtils.EStatusIcon.Attention,
                _ => AvaUtils.EStatusIcon.Off,
            };
            var icon = AvaUtils.GetAppIcon(_config.SystemProxyItem.SysProxyType);
            Icon = icon;
            var tray = TrayIcon.GetIcons(Application.Current!);
            if (tray is { Count: > 0 })
            {
                tray[0].Icon = icon;
            }
        }
        catch (Exception ex)
        {
            Logging.SaveLog("RefreshStatusIcon", ex);
        }
    }

    private void ShowPage(EPage target)
    {
        try
        {
            if (target == EPage.Excluded)
            {
                EnsureExcluded();
            }
            else if (target == EPage.Routing)
            {
                EnsureRouting();
            }
        }
        catch (Exception ex)
        {
            Logging.SaveLog("ShowPage", ex);
        }

        _page = target;
        foreach (var (page, view, nav) in Pages)
        {
            var on = page == target;
            nav.Classes.Set("on", on);
            view.IsVisible = on;
            view.Opacity = on ? 1 : 0;
            view.RenderTransform = TransformOperations.Parse(on ? "translateY(0px)" : "translateY(12px)");
        }
        // The old status bar stays out of sight on every page: the switch and its tick boxes are on Home, the rule
        // sets on Routing. Its view is kept in the window because the tray icon and the hotkeys work through it.
        statusBarHost.IsVisible = false;
    }

    private void EnsureExcluded()
    {
        if (_excludedView != null)
        {
            return;
        }
        _excludedView = new ExcludedAppsView { ViewModel = new ExcludedAppsViewModel() };
        _excludedView.Changed += async (_, _) =>
        {
            _homeView?.ViewModel?.RefreshExcluded();
            if (ViewModel is { } vm)
            {
                await vm.Reload();
            }
        };
        pageExcluded.Content = _excludedView;
    }

    private void EnsureRouting()
    {
        if (_routingView != null)
        {
            _ = _routingView.ViewModel?.RefreshRoutingItems();
            return;
        }
        _routingView = new RoutingView { ViewModel = new RoutingSettingViewModel() };
        _routingView.Changed += async (_, _) =>
        {
            if (ViewModel is { } vm)
            {
                await vm.ApplyRoutingChangedAsync();
            }
        };
        pageRouting.Content = _routingView;
    }

    /// <summary>
    /// "Add a server" on the Servers page opens one menu with every way to add: the quick ones first, then the kinds
    /// to fill in by hand, then the two that combine servers. The commands are this window's.
    /// </summary>
    private void WireServersPage(ProfilesView view)
    {
        if (ViewModel is not { } vm)
        {
            return;
        }
        var flyout = new MenuFlyout();

        void Add(string header, Func<Task> run)
        {
            var item = new MenuItem { Header = header };
            item.Click += async (_, _) => await run();
            flyout.Items.Add(item);
        }
        void AddCommand(string header, System.Windows.Input.ICommand command, ItemsControl? under = null)
        {
            var item = new MenuItem { Header = header, Command = command };
            (under?.Items ?? flyout.Items).Add(item);
        }

        // From something you already have
        Add("Paste a link from the clipboard", AddServerViaClipboardAsync);
        if (Utils.IsWindows())
        {
            Add("Scan a QR code on the screen", ScanScreenTaskAsync);
        }
        AddCommand("Read a QR code from a picture", vm.AddServerViaImageCmd);
        flyout.Items.Add(new Separator());

        // A link that servers come from
        AddCommand("Add a subscription", vm.ProfilesViewModel.AddSubCmd);
        flyout.Items.Add(new Separator());

        // Combining servers
        AddCommand("Chain: go through several servers in a row", vm.AddProxyChainServerCmd);
        AddCommand("Auto-select group: use the fastest of several", vm.AddPolicyGroupServerCmd);
        flyout.Items.Add(new Separator());

        // v2pher's own kinds
        Add("SSH server", () => vm.AddQuickServerAsync(QuickServerViewModel.KindSsh));
        Add("MasterDNS tunnel", () => vm.AddQuickServerAsync(TunnelHelperManager.MasterDns));
        Add("DNSTT tunnel", () => vm.AddQuickServerAsync(TunnelHelperManager.Dnstt));
        flyout.Items.Add(new Separator());

        // Every other kind, filled in by hand, one level down so the menu stays short
        var byHand = new MenuItem { Header = "Fill in by hand" };
        (string Header, System.Windows.Input.ICommand Command)[] kinds =
        [
            (ResUI.menuAddVlessServer, vm.AddVlessServerCmd),
            (ResUI.menuAddVmessServer, vm.AddVmessServerCmd),
            (ResUI.menuAddTrojanServer, vm.AddTrojanServerCmd),
            (ResUI.menuAddShadowsocksServer, vm.AddShadowsocksServerCmd),
            (ResUI.menuAddHysteria2Server, vm.AddHysteria2ServerCmd),
            (ResUI.menuAddTuicServer, vm.AddTuicServerCmd),
            (ResUI.menuAddWireguardServer, vm.AddWireguardServerCmd),
            (ResUI.menuAddAnytlsServer, vm.AddAnytlsServerCmd),
            (ResUI.menuAddNaiveServer, vm.AddNaiveServerCmd),
            (ResUI.menuAddMasqueServer, vm.AddMasqueServerCmd),
            (ResUI.menuAddSocksServer, vm.AddSocksServerCmd),
            (ResUI.menuAddHttpServer, vm.AddHttpServerCmd),
            (ResUI.menuAddAetherServer, vm.AddAetherServerCmd),
            (ResUI.menuAddCustomServer, vm.AddCustomServerCmd),
            (ResUI.menuAddCustomOutboundServer, vm.AddCustomOutboundServerCmd),
        ];
        foreach (var (header, command) in kinds)
        {
            AddCommand(header, command, byHand);
        }
        flyout.Items.Add(byHand);

        view.AddServerButton.Flyout = flyout;
        view.ChainButton.Command = vm.AddProxyChainServerCmd;
    }

    #endregion v2pher: pages

    private async void MenuDonate_Click(object? sender, RoutedEventArgs e)
    {
        // PattN: the window of PattN's donation wallets
        await new DonateWindow().ShowDialog(this);
    }

    private void MenuSettingsSetUWP_Click(object? sender, RoutedEventArgs e)
    {
        ProcUtils.ProcessStart(Utils.GetBinPath("EnableLoopback.exe"));
    }

    public async Task AddServerViaClipboardAsync()
    {
        var clipboardData = await AvaUtils.GetClipboardData(this);
        if (clipboardData.IsNotEmpty() && ViewModel != null)
        {
            await ViewModel.AddServerViaClipboardAsync(clipboardData);
        }
    }

    public async Task ScanScreenTaskAsync()
    {
        ShowHideWindow(false);

        await Task.Delay(200);

        var bytes = QRCodeAvaloniaUtils.CaptureScreen();
        if (bytes != null && ViewModel != null)
        {
            await ViewModel.ScanScreenResult(bytes);
        }

        ShowHideWindow(true);
    }

    private void MenuCheckUpdate_Click(object? sender, RoutedEventArgs e)
    {
        _checkUpdateView ??= new CheckUpdateView();
        _checkUpdateView.ViewModel = ViewModel?.CheckUpdateViewModel;
        DialogHost.Show(_checkUpdateView);

        AppEvents.HasUpdateNotified.Publish(false);
    }

    private void MenuBackupAndRestore_Click(object? sender, RoutedEventArgs e)
    {
        _backupAndRestoreView ??= new BackupAndRestoreView();
        _backupAndRestoreView.ViewModel = ViewModel?.BackupAndRestoreViewModel;
        DialogHost.Show(_backupAndRestoreView);
    }

    private async void MenuClose_Click(object? sender, RoutedEventArgs e)
    {
        try
        {
            if (await UI.ShowYesNo(ResUI.menuExitTips) != ButtonResult.Yes)
            {
                return;
            }

            _blCloseByUser = true;
            StorageUI();

            await AppManager.Instance.AppExitAsync(true);
        }
        catch
        {
            // Ignore
        }
    }

    private void Shutdown(bool obj)
    {
        if (obj is bool b && _blCloseByUser == false)
        {
            _blCloseByUser = b;
        }
        StorageUI();
        if (Application.Current?.ApplicationLifetime is IClassicDesktopStyleApplicationLifetime desktop)
        {
            HotkeyManager.Instance.Dispose();
            desktop.Shutdown();
        }
    }

    #endregion Event

    #region UI

    public void ShowHideWindow(bool? blShow)
    {
        var bl = blShow ??
                    (Utils.IsLinux() || Utils.IsMacOS()
                    ? (!AppManager.Instance.ShowInTaskbar ^ (WindowState == WindowState.Minimized))
                    : !AppManager.Instance.ShowInTaskbar);
        if (bl)
        {
            Show();
            if (WindowState == WindowState.Minimized)
            {
                WindowState = WindowState.Normal;
            }
            Activate();
            Focus();
        }
        else
        {
            if (Utils.IsLinux() && _config.UiItem.Hide2TrayWhenClose == false)
            {
                WindowState = WindowState.Minimized;
                return;
            }

            foreach (var ownedWindow in OwnedWindows)
            {
                ownedWindow.Close();
            }
            Hide();
        }

        AppManager.Instance.ShowInTaskbar = bl;
    }

    protected override void OnLoaded(object? sender, RoutedEventArgs e)
    {
        base.OnLoaded(sender, e);
        if (_config.UiItem.AutoHideStartup)
        {
            ShowHideWindow(false);
        }
    }

    private void StorageUI()
    {
        ConfigTextHandler.SaveWindowSizeItem(GetType().Name, Width, Height);
    }

    // v2pher: one layout. The list of servers is the Servers page; the log, and the Clash views when a Clash core
    // runs, are the Logs page. The old side-by-side and stacked arrangements are gone with the old shell.
    private void UpdateLayout(EGirdOrientation orientation, SingleReplaceableDisposable disposable)
    {
        var currentLayoutDisposables = new MultipleDisposable();
        disposable.Create(currentLayoutDisposables);
        _msgView ??= new MsgView
        {
            DataContext = ViewModel?.MsgViewModel,
        };
        if (_profilesView == null)
        {
            _profilesView = new ProfilesView
            {
                DataContext = ViewModel?.ProfilesViewModel,
            };
            WireServersPage(_profilesView);
            _profilesView.SubscriptionUpdateRequested += async id =>
            {
                if (ViewModel is { } main)
                {
                    await main.UpdateSubscriptionNowAsync(id);
                }
            };
        }
        _clashProxiesView ??= new ClashProxiesView
        {
            DataContext = ViewModel?.ClashProxiesViewModel,
        };
        _clashConnectionsView ??= new ClashConnectionsView
        {
            DataContext = ViewModel?.ClashConnectionsViewModel,
        };

        tabProfiles.Content = _profilesView;
        tabContent.Content = _msgView;
        this.WhenAnyValue(x => x.ViewModel!.ShowClashUI)
            .ObserveOn(RxSchedulers.MainThreadScheduler)
            .Subscribe(show =>
            {
                if (show)
                {
                    tabStripH.ItemsSource = new List<string>
                    {
                        ResUI.MsgInformationTitle,
                        ResUI.TbProxies,
                        ResUI.TbConnections,
                    };
                    tabStripH.IsVisible = true;
                }
                else
                {
                    tabStripH.IsVisible = false;
                    tabStripH.ItemsSource = new List<string>();
                    tabContent.Content = _msgView;
                }
            }).DisposeWith(currentLayoutDisposables);
        tabStripH.GetObservable(SelectingItemsControl.SelectedIndexProperty)
            .Subscribe(index =>
            {
                tabContent.Content = index switch
                {
                    1 => _clashProxiesView,
                    2 => _clashConnectionsView,
                    _ => _msgView,
                };
            }).DisposeWith(currentLayoutDisposables);
    }

    private void AddHelpMenuItem()
    {
        var coreInfo = CoreInfoManager.Instance.GetCoreInfo();
        foreach (var it in coreInfo
            .Where(t => t.CoreType is not ECoreType.v2fly
                        and not ECoreType.hysteria))
        {
            var item = new MenuItem()
            {
                Tag = it.Url?.Replace(@"/releases", ""),
                Header = string.Format(ResUI.menuWebsiteItem, it.CoreType.ToString().Replace("_", " ")).UpperFirstChar()
            };
            item.Click += MenuItem_Click;
            menuHelp.Items.Add(item);
        }

        // PattN: the licenses of the Aether programs a release ships beside the core (critique 28), where it ships them
        if (File.Exists(ServiceLib.Aether.AetherBinaries.BundledNoticeFile))
        {
            var notice = new MenuItem() { Header = ResUI.menuAetherLicenses };
            notice.Click += (_, _) => ServiceLib.Aether.AetherBinaries.OpenNotice();
            menuHelp.Items.Add(notice);
        }
    }

    private void MenuItem_Click(object? sender, RoutedEventArgs e)
    {
        if (sender is MenuItem item)
        {
            ProcUtils.ProcessStart(item.Tag?.ToString());
        }
    }

    #endregion UI
}
