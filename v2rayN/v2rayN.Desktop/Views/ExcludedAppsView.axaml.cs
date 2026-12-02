using Avalonia.Media.Transformation;
using Avalonia.Platform.Storage;
using v2rayN.Desktop.Common;

namespace v2rayN.Desktop.Views;

/// <summary>
/// v2pher: the Excluded apps page of the main window, for an <see cref="ExcludedAppsViewModel" />. Every change is
/// written at once; there is nothing to confirm or cancel. The window raises <see cref="Changed" /> and the core reloads.
/// </summary>
public partial class ExcludedAppsView : ReactiveUserControl<ExcludedAppsViewModel>
{
    private static readonly IBrush Green = new SolidColorBrush(Color.Parse("#35E07A"));
    private static readonly IBrush Rail = new SolidColorBrush(Color.Parse("#2E2E31"));
    private static readonly IBrush Ground = new SolidColorBrush(Color.Parse("#0B0B0C"));
    private static readonly IBrush Dim = new SolidColorBrush(Color.Parse("#9B9891"));

    /// <summary>The list was saved; the core has to be reloaded for it to apply.</summary>
    public event EventHandler? Changed;

    public ExcludedAppsView()
    {
        InitializeComponent();

        btnMaster.Click += async (_, _) =>
        {
            if (ViewModel is { } vm)
            {
                vm.Enabled = !vm.Enabled;
                await CommitAsync();
            }
        };
        btnBrowse.Click += async (_, _) => await BrowseAsync();
        btnRefresh.Click += async (_, _) => await RefreshAsync();
        txtFilter.TextChanged += (_, _) => ViewModel?.ApplyFilter(txtFilter.Text);
        AttachedToVisualTree += async (_, _) =>
        {
            Paint();
            await RefreshAsync();
        };
        this.WhenAnyValue(v => v.ViewModel).Subscribe(_ => Paint());

        // Dragging: a row is picked up with the pointer, a label follows it, and letting go over the other list moves
        // the app there. Done with the pointer alone, so it behaves the same wherever the app runs.
        AddHandler(PointerMovedEvent, OnDragMove, RoutingStrategies.Bubble, true);
        AddHandler(PointerReleasedEvent, OnDragEnd, RoutingStrategies.Bubble, true);
        AddHandler(PointerCaptureLostEvent, (_, _) => EndDrag(), RoutingStrategies.Bubble, true);
    }

    #region Drag between the lists

    private static readonly IBrush Line = new SolidColorBrush(Color.Parse("#2E2E31"));
    private static readonly IBrush Ink = new SolidColorBrush(Color.Parse("#EDEBE6"));
    private object? _dragItem;
    private Point _dragStart;
    private bool _dragging;

    private void Row_PointerPressed(object? sender, PointerPressedEventArgs e)
    {
        if (sender is not Control { DataContext: { } item } row || !e.GetCurrentPoint(row).Properties.IsLeftButtonPressed)
        {
            return;
        }
        if (item is not RunningAppItem && item is not ExcludedAppRow)
        {
            return;
        }
        _dragItem = item;
        _dragStart = e.GetPosition(this);
        _dragging = false;
        e.Pointer.Capture(row);
    }

    private void OnDragMove(object? sender, PointerEventArgs e)
    {
        if (_dragItem == null)
        {
            return;
        }
        var at = e.GetPosition(this);
        if (!_dragging)
        {
            if (Math.Abs(at.X - _dragStart.X) + Math.Abs(at.Y - _dragStart.Y) < 8)
            {
                return;
            }
            _dragging = true;
            dragGhostText.Text = _dragItem is RunningAppItem running ? $"Exclude {running.Name}" : $"Stop excluding {((ExcludedAppRow)_dragItem).Name}";
            dragGhost.IsVisible = true;
        }
        Canvas.SetLeft(dragGhost, at.X + 14);
        Canvas.SetTop(dragGhost, at.Y + 10);

        // Show where letting go will land
        var overExcluded = _dragItem is RunningAppItem && Over(zoneExcluded, e);
        var overRunning = _dragItem is ExcludedAppRow && Over(zoneRunning, e);
        zoneExcluded.BorderBrush = overExcluded ? Ink : Line;
        zoneRunning.BorderBrush = overRunning ? Ink : Line;
    }

    private async void OnDragEnd(object? sender, PointerReleasedEventArgs e)
    {
        var item = _dragItem;
        var dragging = _dragging;
        var overExcluded = Over(zoneExcluded, e);
        var overRunning = Over(zoneRunning, e);
        if (item != null)
        {
            e.Pointer.Capture(null);
        }
        EndDrag();
        if (!dragging || ViewModel is not { } vm)
        {
            return;
        }
        if (item is RunningAppItem running && overExcluded && vm.AddRunning(running))
        {
            await TurnOnAndCommitAsync();
        }
        else if (item is ExcludedAppRow row && overRunning)
        {
            vm.Remove(row);
            await CommitAsync();
        }
    }

    private void EndDrag()
    {
        _dragItem = null;
        _dragging = false;
        dragGhost.IsVisible = false;
        zoneExcluded.BorderBrush = Line;
        zoneRunning.BorderBrush = Line;
    }

    private static bool Over(Control zone, PointerEventArgs e)
    {
        var at = e.GetPosition(zone);
        return at.X >= 0 && at.Y >= 0 && at.X <= zone.Bounds.Width && at.Y <= zone.Bounds.Height;
    }

    #endregion Drag between the lists

    private void Paint()
    {
        if (ViewModel is not { } vm)
        {
            return;
        }
        txtCount.Text = vm.CountText;
        txtEmpty.IsVisible = vm.Apps.Count == 0;
        masterTrack.Background = vm.Enabled ? Green : Rail;
        masterKnob.Background = vm.Enabled ? Ground : Dim;
        masterKnob.RenderTransform = TransformOperations.Parse(vm.Enabled ? "translateX(12px)" : "translateX(0px)");
        txtMaster.Text = vm.Enabled ? "Exclusions on" : "Exclusions off";
    }

    private async Task CommitAsync()
    {
        if (ViewModel is not { } vm)
        {
            return;
        }
        Paint();
        if (await vm.SaveAsync())
        {
            Changed?.Invoke(this, EventArgs.Empty);
        }
        else
        {
            NoticeManager.Instance.Enqueue(ResUI.OperationFailed);
        }
    }

    private async Task BrowseAsync()
    {
        // A program is an .exe on Windows; elsewhere it has no extension to filter by
        var path = await UI.OpenFileDialog(new FilePickerFileType("Programs") { Patterns = [Utils.IsWindows() ? "*.exe" : "*"] });
        if (ViewModel?.AddPath(path) == true)
        {
            await TurnOnAndCommitAsync();
        }
    }

    private async Task RefreshAsync()
    {
        if (ViewModel is { } vm)
        {
            await vm.LoadRunningAsync();
        }
    }

    /// <summary>Adding an app is asking for it to be excluded, so the list is switched on with it.</summary>
    private async Task TurnOnAndCommitAsync()
    {
        if (ViewModel is { } vm)
        {
            vm.Enabled = true;
        }
        await CommitAsync();
    }

    private async void Exclude_Click(object? sender, RoutedEventArgs e)
    {
        if (sender is Button { DataContext: RunningAppItem item } && ViewModel?.AddRunning(item) == true)
        {
            await TurnOnAndCommitAsync();
        }
    }

    private async void Remove_Click(object? sender, RoutedEventArgs e)
    {
        if (sender is Button { DataContext: ExcludedAppRow row })
        {
            ViewModel?.Remove(row);
            await CommitAsync();
        }
    }

    private async Task SetModeAsync(object? sender, bool proxy, bool tun)
    {
        if (sender is Button { DataContext: ExcludedAppRow row })
        {
            ViewModel?.SetMode(row, proxy, tun);
            await CommitAsync();
        }
    }

    private async void Both_Click(object? sender, RoutedEventArgs e)
    {
        await SetModeAsync(sender, true, true);
    }

    private async void Proxy_Click(object? sender, RoutedEventArgs e)
    {
        await SetModeAsync(sender, true, false);
    }

    private async void Tun_Click(object? sender, RoutedEventArgs e)
    {
        await SetModeAsync(sender, false, true);
    }
}
