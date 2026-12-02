using v2rayN.Desktop.Common;

namespace v2rayN.Desktop.Views;

/// <summary>
/// v2pher: the Routing page of the main window, for a <see cref="RoutingSettingViewModel" />: the rule sets with the one
/// in use, and the domain strategy. The same model the old Routing window used; what changed is that it is a page.
/// </summary>
public partial class RoutingView : ReactiveUserControl<RoutingSettingViewModel>
{
    private readonly DispatcherTimer _watch = new() { Interval = TimeSpan.FromMilliseconds(400) };

    /// <summary>The rule sets or the domain strategy changed; the core has to be reloaded.</summary>
    public event EventHandler? Changed;

    public RoutingView()
    {
        InitializeComponent();

        cmbdomainStrategy.ItemsSource = Global.DomainStrategies;
        cmbdomainStrategy4Singbox.ItemsSource = Global.DomainStrategies4Sbox;

        btnAdd.Click += async (_, _) =>
        {
            if (ViewModel is { } vm)
            {
                await vm.RoutingAdvancedEditAsync(true);
            }
        };
        btnDocs.Click += (_, _) => ProcUtils.ProcessStart("https://xtls.github.io/config/routing.html");

        // The model marks itself modified from several places (a save in the rule editor, the domain strategy, an
        // import); watching the mark covers all of them.
        _watch.Tick += (_, _) => Watch();
        AttachedToVisualTree += (_, _) => _watch.Start();
        DetachedFromVisualTree += (_, _) => _watch.Stop();

        this.WhenActivated(disposables =>
        {
            this.Bind(ViewModel, vm => vm.DomainStrategy, v => v.cmbdomainStrategy.SelectedValue).DisposeWith(disposables);
            this.Bind(ViewModel, vm => vm.DomainStrategy4Singbox, v => v.cmbdomainStrategy4Singbox.SelectedValue).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.RoutingAdvancedImportRulesCmd, v => v.btnImport).DisposeWith(disposables);

            ViewModel?.ShowYesNoInteraction.RegisterHandler(async interaction =>
            {
                var result = await UI.ShowYesNo(interaction.Input);
                interaction.SetOutput(result == ButtonResult.Yes);
            }).DisposeWith(disposables);
        });
    }

    private void Watch()
    {
        if (ViewModel is not { } vm)
        {
            return;
        }
        var count = vm.RoutingItems.Count;
        txtCount.Text = count == 1 ? "1 RULE SET" : $"{count} RULE SETS";
        if (vm.IsModified)
        {
            vm.IsModified = false;
            Changed?.Invoke(this, EventArgs.Empty);
        }
    }

    private RoutingItemModel? Pick(object? sender)
    {
        if (sender is Button { DataContext: RoutingItemModel row } && ViewModel is { } vm)
        {
            vm.SelectedSource = row;
            vm.SelectedSources = new List<RoutingItemModel> { row };
            return row;
        }
        return null;
    }

    private async void Use_Click(object? sender, RoutedEventArgs e)
    {
        if (Pick(sender) != null)
        {
            await ViewModel!.RoutingAdvancedSetDefault();
        }
    }

    private async void Edit_Click(object? sender, RoutedEventArgs e)
    {
        if (Pick(sender) != null)
        {
            await ViewModel!.RoutingAdvancedEditAsync(false);
        }
    }

    private async void Remove_Click(object? sender, RoutedEventArgs e)
    {
        if (Pick(sender) != null)
        {
            await ViewModel!.RoutingAdvancedRemoveAsync();
        }
    }
}
