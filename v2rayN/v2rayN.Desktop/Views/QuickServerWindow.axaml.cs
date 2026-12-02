using System.ComponentModel;
using v2rayN.Desktop.Base;

namespace v2rayN.Desktop.Views;

/// <summary>
/// v2pher: the editor of an SSH server, a MasterDNS tunnel or a DNSTT tunnel, for a <see cref="QuickServerViewModel" />.
/// One window; the kind decides which fields show and what they are called.
/// </summary>
public partial class QuickServerWindow : WindowBase<QuickServerViewModel>
{
    // MasterDNS's DATA_ENCRYPTION_METHOD values, as its settings file lists them
    private static readonly string[] Methods =
    [
        "0  None",
        "1  XOR",
        "2  ChaCha20",
        "3  AES-128-GCM",
        "4  AES-192-GCM",
        "5  AES-256-GCM",
    ];

    private QuickServerViewModel? _bound;

    public QuickServerWindow()
    {
        InitializeComponent();

        cmbMethod.ItemsSource = Methods;
        cmbMethod.SelectionChanged += (_, _) =>
        {
            if (ViewModel is { } vm && cmbMethod.SelectedIndex >= 0)
            {
                vm.Method = cmbMethod.SelectedIndex.ToString();
            }
        };
        btnCancel.Click += (_, _) => Close();
        btnDoh.Click += (_, _) => SetMode("doh");
        btnDot.Click += (_, _) => SetMode("dot");
        btnUdp.Click += (_, _) => SetMode("udp");
        btnInnerSocks.Click += (_, _) => SetInner("socks");
        btnInnerSsh.Click += (_, _) => SetInner("ssh");

        this.WhenAnyValue(v => v.ViewModel).Subscribe(Bind);
        this.WhenActivated(disposables =>
        {
            this.BindCommand(ViewModel, vm => vm.SaveCmd, v => v.btnSave).DisposeWith(disposables);
        });
    }

    private void Bind(QuickServerViewModel? vm)
    {
        if (_bound != null)
        {
            _bound.PropertyChanged -= OnChanged;
        }
        _bound = vm;
        if (vm == null)
        {
            return;
        }
        DataContext = vm;
        vm.PropertyChanged += OnChanged;
        cmbMethod.SelectedIndex = int.TryParse(vm.Method, out var method) && method >= 0 && method < Methods.Length ? method : 1;
        Paint();
    }

    private void OnChanged(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName is nameof(QuickServerViewModel.Kind) or nameof(QuickServerViewModel.Inner) or nameof(QuickServerViewModel.ResolverMode))
        {
            Paint();
        }
    }

    private void SetMode(string mode)
    {
        if (ViewModel is { } vm)
        {
            vm.ResolverMode = mode;
        }
    }

    private void SetInner(string inner)
    {
        if (ViewModel is { } vm)
        {
            vm.Inner = inner;
        }
    }

    /// <summary>Which fields show, and what they are called, for the kind being edited.</summary>
    private void Paint()
    {
        if (ViewModel is not { } vm)
        {
            return;
        }
        var ssh = vm.Kind == QuickServerViewModel.KindSsh;
        var master = vm.Kind == TunnelHelperManager.MasterDns;
        var dnstt = vm.Kind == TunnelHelperManager.Dnstt;
        var verb = vm.IsNew ? "New" : "Edit";

        txtKind.Text = ssh ? "SSH" : (master ? "MASTERDNS, A DNS TUNNEL" : "DNSTT, A DNS TUNNEL");
        txtTitle.Text = ssh ? $"{verb} SSH server" : (master ? $"{verb} MasterDNS tunnel" : $"{verb} DNSTT tunnel");
        Title = txtTitle.Text;
        txtAbout.Text = ssh
            ? "Traffic goes through an SSH connection to your server. Runs on the sing-box core."
            : (master
                ? "Traffic travels inside DNS queries to a MasterDNS server. Slow, but it works where only DNS gets out. Usable alone or as a hop of a proxy chain."
                : "Traffic travels inside DNS queries to a DNSTT server. Slow, but it works where only DNS gets out. Usable alone or as a hop of a proxy chain.");

        panelTunnel.IsVisible = !ssh;
        panelAddress.IsVisible = ssh;
        panelSsh.IsVisible = ssh || (dnstt && vm.Inner == "ssh");
        panelMethod.IsVisible = master;
        panelMode.IsVisible = dnstt;
        panelInner.IsVisible = dnstt;

        labKey.Text = master ? "Encryption key" : "Server's public key";
        hintKey.Text = master
            ? "The key the server was set up with (ENCRYPTION_KEY in its settings)."
            : "The contents of the server's server.pub file: 64 letters and digits.";
        labResolvers.Text = master ? "Resolvers (optional)" : "Resolver";
        hintResolvers.Text = master
            ? "DNS resolvers to send the queries through, one per line, for example 8.8.8.8 or 1.1.1.1:5353. Leave it empty to use the list that ships with the client."
            : vm.ResolverMode switch
            {
                "dot" => "A DNS-over-TLS resolver, as host:port. Example: dns.google:853",
                "udp" => "A plain DNS resolver, as address:port. Example: 8.8.8.8:53. Plain UDP is the easiest for a network to spot.",
                _ => "A DNS-over-HTTPS resolver, as a web address. Example: https://dns.google/dns-query",
            };

        btnDoh.Classes.Set("on", vm.ResolverMode == "doh");
        btnDot.Classes.Set("on", vm.ResolverMode == "dot");
        btnUdp.Classes.Set("on", vm.ResolverMode == "udp");
        btnInnerSocks.Classes.Set("on", vm.Inner != "ssh");
        btnInnerSsh.Classes.Set("on", vm.Inner == "ssh");

        // Say so now if the tunnel's program did not come with this copy of v2pher, rather than at connect.
        var missing = !ssh && TunnelHelperManager.FindProgram(vm.Kind) == null;
        txtProgram.IsVisible = missing;
        if (missing)
        {
            txtProgram.Text = $"The {TunnelHelperManager.NameOf(vm.Kind)} client program is not in {TunnelHelperManager.FolderOf(vm.Kind)}. The server can be saved, but it will not connect until the program is there.";
        }
    }
}
