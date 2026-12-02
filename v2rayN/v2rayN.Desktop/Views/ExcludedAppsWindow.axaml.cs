using Avalonia.Platform.Storage;
using v2rayN.Desktop.Base;
using v2rayN.Desktop.Common;

namespace v2rayN.Desktop.Views;

/// <summary>
/// v2pher: the Excluded apps window, for an <see cref="ExcludedAppsViewModel" />: the excluded apps on the left, each
/// with where it is excluded; on the right the programs running now, to add with a click, or a program file to browse to.
/// </summary>
public partial class ExcludedAppsWindow : WindowBase<ExcludedAppsViewModel>
{
    public ExcludedAppsWindow()
    {
        InitializeComponent();

        btnCancel.Click += (s, e) => Close();
        btnAdd.Click += (s, e) => AddSelected();
        btnBrowse.Click += async (s, e) => await BrowseAsync();
        btnRefresh.Click += async (s, e) => await RefreshAsync();
        lstRunning.DoubleTapped += (s, e) => AddSelected();
        txtFilter.TextChanged += (s, e) => ViewModel?.ApplyFilter(txtFilter.Text);
        Loaded += async (s, e) => await RefreshAsync();

        this.WhenActivated(disposables =>
        {
            this.Bind(ViewModel, vm => vm.Enabled, v => v.togEnabled.IsChecked).DisposeWith(disposables);
            this.BindCommand(ViewModel, vm => vm.SaveCmd, v => v.btnSave).DisposeWith(disposables);
        });
    }

    private void AddSelected()
    {
        if (lstRunning.SelectedItem is RunningAppItem item)
        {
            ViewModel?.AddRunning(item);
        }
    }

    private async Task BrowseAsync()
    {
        var path = await UI.OpenFileDialog(new FilePickerFileType("Programs") { Patterns = ["*.exe"] });
        ViewModel?.AddPath(path);
    }

    private async Task RefreshAsync()
    {
        if (ViewModel is { } vm)
        {
            await vm.LoadRunningAsync();
        }
    }

    private void Remove_Click(object? sender, RoutedEventArgs e)
    {
        if (sender is Button { DataContext: ExcludedAppRow row })
        {
            ViewModel?.Remove(row);
        }
    }
}
