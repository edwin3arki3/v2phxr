using v2rayN.Desktop.Base;

namespace v2rayN.Desktop.Views;

/// <summary>
/// v2pher: the chain builder window, for a <see cref="ChainBuilderViewModel" />: the hops in the order traffic takes
/// them on the left, the user's servers to add from on the right.
/// </summary>
public partial class ChainBuilderWindow : WindowBase<ChainBuilderViewModel>
{
    private ChainBuilderViewModel? _bound;

    public ChainBuilderWindow()
    {
        InitializeComponent();

        btnCancel.Click += (_, _) => Close();

        // A new server for the chain: the protocol is picked from this list, and its own form asks for what it needs
        var kinds = new MenuFlyout();
        void Kind(string header, EConfigType type, string? quickKind = null)
        {
            var item = new MenuItem { Header = header };
            item.Click += async (_, _) =>
            {
                if (ViewModel is { } vm)
                {
                    await vm.AddNewAsync(type, quickKind);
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
        btnNew.Flyout = kinds;
        this.WhenAnyValue(v => v.ViewModel).Subscribe(Bind);
        this.WhenActivated(disposables =>
        {
            this.BindCommand(ViewModel, vm => vm.SaveCmd, v => v.btnSave).DisposeWith(disposables);
        });
    }

    private void Bind(ChainBuilderViewModel? vm)
    {
        if (_bound != null)
        {
            _bound.Hops.CollectionChanged -= OnHopsChanged;
        }
        _bound = vm;
        if (vm == null)
        {
            return;
        }
        DataContext = vm;
        txtTitle.Text = vm.IsNew ? "New proxy chain" : "Edit proxy chain";
        Title = txtTitle.Text;
        vm.Hops.CollectionChanged += OnHopsChanged;
        txtEmpty.IsVisible = vm.Hops.Count == 0;
    }

    private void OnHopsChanged(object? sender, System.Collections.Specialized.NotifyCollectionChangedEventArgs e)
    {
        txtEmpty.IsVisible = _bound == null || _bound.Hops.Count == 0;
    }

    private static ChainHop? HopOf(object? sender)
    {
        return sender is Control { DataContext: ChainHop hop } ? hop : null;
    }

    private void Add_Click(object? sender, RoutedEventArgs e)
    {
        ViewModel?.Add(HopOf(sender));
    }

    private void Remove_Click(object? sender, RoutedEventArgs e)
    {
        ViewModel?.Remove(HopOf(sender));
    }

    private void Up_Click(object? sender, RoutedEventArgs e)
    {
        ViewModel?.Move(HopOf(sender), -1);
    }

    private void Down_Click(object? sender, RoutedEventArgs e)
    {
        ViewModel?.Move(HopOf(sender), 1);
    }
}
