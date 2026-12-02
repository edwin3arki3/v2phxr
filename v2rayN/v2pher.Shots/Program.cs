using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Interactivity;
using Avalonia.Styling;
using Avalonia.Threading;
using ReactiveUI.Avalonia;
using ServiceLib.Manager;
using ServiceLib.Models.Dto;
using ServiceLib.ViewModels;
using v2rayN.Desktop.Views;

namespace v2pher.Shots;

/// <summary>
/// v2pher: draws the app's screens to PNG files without a display. It runs the app's own Application class, so the
/// pictures have the app's own theme, fonts and styles. The last part starts the real main window on a fresh settings
/// folder and opens every page of the top bar: a picture of each, and a check that a fresh install starts at all.
/// </summary>
public static class Program
{
    public static int Main(string[] args)
    {
        var folder = args.Length > 0 ? args[0] : "shots";
        Directory.CreateDirectory(folder);

        AppBuilder.Configure<v2rayN.Desktop.App>()
            .UseSkia()
            .UseHeadless(new AvaloniaHeadlessPlatformOptions { UseHeadlessDrawing = false })
            .UseReactiveUI(_ => { })
            .SetupWithoutStarting();

        foreach (var state in new[] { EHomeState.Off, EHomeState.Connecting, EHomeState.On, EHomeState.Failed })
        {
            var view = new HomeView { ViewModel = HomeViewModel.CreateDemo(state) };
            Try($"home-{state}", () => Shoot(folder, $"home-{state}", view));
        }

        Try("home-chain", () =>
        {
            // The servers the chain's hops are, each in the country its flag names
            var servers = new List<ProfileItemModel>
            {
                new() { IndexId = "demo-1", Remarks = "\U0001F1EC\U0001F1E7 London" },
                new() { IndexId = "demo-2", Remarks = "\U0001F1E9\U0001F1EA Frankfurt" },
                new() { IndexId = "demo-3", Remarks = "\U0001F1E8\U0001F1E6 Toronto" },
            };
            Shoot(folder, "home-chain", new HomeView { Servers = () => servers, ViewModel = HomeViewModel.CreateDemoChain() });
        });
        Try("home-leak", () => Shoot(folder, "home-leak", new HomeView { ViewModel = HomeViewModel.CreateDemoLeak() }));
        Try("excluded-apps", () => Shoot(folder, "excluded-apps", new ExcludedAppsView { ViewModel = ExcludedAppsViewModel.CreateDemo() }));
        Try("routing", () =>
        {
            // The model's own loading needs the settings and fails quietly here; the rows are given by hand.
            var routing = new RoutingSettingViewModel();
            routing.RoutingItems.Add(new RoutingItemModel { Remarks = "Bypass the local country", RuleNum = 8, IsActive = true });
            routing.RoutingItems.Add(new RoutingItemModel { Remarks = "Blocked sites only", RuleNum = 11 });
            routing.RoutingItems.Add(new RoutingItemModel { Remarks = "Everything through the VPN", RuleNum = 4 });
            Shoot(folder, "routing", new RoutingView { ViewModel = routing });
        });

        var started = false;
        Try("shell", () =>
        {
            if (!AppManager.Instance.InitApp())
            {
                Console.WriteLine("shell: the app could not load its settings");
                return;
            }
            AppManager.Instance.WindowDialog = new v2rayN.Desktop.Manager.WindowDialog();
            AppManager.Instance.InitComponents();

            var model = new MainWindowViewModel();
            var window = new MainWindow { ViewModel = model, Width = 1120, Height = 720 };
            window.Show();
            Pump(60);
            Save(window, folder, "shell-first-launch");

            // Two made-up servers, so that the cards of the Servers page have something to show
            _ = model.AddServerViaClipboardAsync(
                "vless://11111111-1111-1111-1111-111111111111@198.51.100.10:443?type=ws&security=tls&sni=example.com#%F0%9F%87%A9%F0%9F%87%AA%20Sample%20Frankfurt\n"
                + "trojan://password@203.0.113.20:443?security=tls&sni=example.org#%F0%9F%87%A8%F0%9F%87%A6%20Sample%20Toronto");
            Pump(60);
            (string Name, string Button)[] pages =
            [
                ("shell-home", "btnNavHome"),
                ("shell-servers", "btnNavServers"),
                ("shell-excluded", "btnNavExcluded"),
                ("shell-routing", "btnNavRouting"),
                ("shell-logs", "btnNavLogs"),
            ];
            foreach (var (name, button) in pages)
            {
                window.FindControl<Button>(button)?.RaiseEvent(new RoutedEventArgs(Button.ClickEvent));
                Pump(40);
                Save(window, folder, name);
            }
            started = true;

            // The editor of v2pher's own kinds of server
            foreach (var kind in new[] { QuickServerViewModel.KindSsh, TunnelHelperManager.MasterDns, TunnelHelperManager.Dnstt })
            {
                var editor = new QuickServerWindow { ViewModel = new QuickServerViewModel(new ServiceLib.Models.Entities.ProfileItem(), kind) };
                editor.Show();
                Pump(6);
                Save(editor, folder, $"editor-{kind}");
                editor.Close();
            }

            // The editor of a rule set
            Try("rule-set", () =>
            {
                var rules = new RoutingRuleSettingWindow { ViewModel = new RoutingRuleSettingViewModel(new ServiceLib.Models.Entities.RoutingItem()) };
                rules.Show();
                Pump(8);
                Save(rules, folder, "rule-set");
                rules.Close();
            });

            // The chain builder, with the two sample servers as its hops
            var chain = new ChainBuilderViewModel(new ServiceLib.Models.Entities.ProfileItem { Remarks = "Frankfurt, then Toronto" });
            var builder = new ChainBuilderWindow { ViewModel = chain };
            builder.Show();
            Pump(20);
            foreach (var server in chain.Available.Take(2).ToList())
            {
                chain.Add(server);
            }
            Pump(6);
            Save(builder, folder, "chain-builder");
            builder.Close();
        });
        Console.WriteLine(started ? "shell: the main window started and every page opened" : "shell: FAILED");

        // The app's own background work (the core, the timers) would keep the process alive.
        Environment.Exit(started ? 0 : 1);
        return 0;
    }

    private static void Try(string name, Action draw)
    {
        try
        {
            draw();
        }
        catch (Exception ex)
        {
            Console.WriteLine($"{name}: not drawn: {ex}");
        }
    }

    /// <summary>Lets the interface work for a while: jobs, frames, and real time for the fades to finish.</summary>
    private static void Pump(int rounds)
    {
        for (var i = 0; i < rounds; i++)
        {
            Dispatcher.UIThread.RunJobs();
            AvaloniaHeadlessPlatform.ForceRenderTimerTick();
            Thread.Sleep(16);
        }
        Dispatcher.UIThread.RunJobs();
    }

    private static void Shoot(string folder, string name, Control view)
    {
        var window = new Window { Width = 1120, Height = 720, Content = view, RequestedThemeVariant = ThemeVariant.Dark };
        window.Show();
        Pump(4);
        Save(window, folder, name);
        window.Close();
    }

    private static void Save(Window window, string folder, string name)
    {
        var file = Path.Combine(folder, $"{name}.png".ToLowerInvariant());
        using (var frame = window.CaptureRenderedFrame())
        {
            frame?.Save(file);
        }
        Console.WriteLine($"{file}: {(File.Exists(file) ? "written" : "not written")}");
    }
}
