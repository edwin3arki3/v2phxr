using Avalonia.Input.Platform;

namespace v2rayN.Desktop.Common;

internal class AvaUtils
{
    public static async Task<string?> GetClipboardData(Window owner)
    {
        try
        {
            var clipboard = TopLevel.GetTopLevel(owner)?.Clipboard;
            if (clipboard == null)
            {
                return null;
            }

            return await clipboard.TryGetTextAsync();
        }
        catch
        {
            return null;
        }
    }

    public static async Task SetClipboardData(Visual? visual, string strData)
    {
        try
        {
            var clipboard = TopLevel.GetTopLevel(visual)?.Clipboard;
            if (clipboard == null)
            {
                return;
            }

            await clipboard.SetTextAsync(strData);
        }
        catch
        {
        }
    }

    /// <summary>v2pher: what the icon of the window and of the tray says about the connection.</summary>
    public enum EStatusIcon
    {
        /// <summary>Not connected: blue.</summary>
        Off,

        /// <summary>Connected: red.</summary>
        On,

        /// <summary>Needs a look: it could not connect, or a leak was found. Yellow.</summary>
        Attention,
    }

    /// <summary>Set by the main window from the Home screen's state.</summary>
    public static EStatusIcon StatusIcon { get; set; } = EStatusIcon.Off;

    private static readonly Dictionary<EStatusIcon, WindowIcon> _statusIcons = new();

    /// <summary>
    /// The app's mark with its own dark ground repainted in the colour of the state: every pixel moves from black
    /// towards that colour by how dark it is, so the white of the mark stays white and the edges stay smooth.
    /// Null when it cannot be made.
    /// </summary>
    private static WindowIcon? StatusAppIcon()
    {
        try
        {
            if (_statusIcons.TryGetValue(StatusIcon, out var cached))
            {
                return cached;
            }
            var colour = Color.Parse(StatusIcon switch
            {
                EStatusIcon.On => "#E5484D",
                EStatusIcon.Attention => "#E0A800",
                _ => "#2F6FED",
            });

            using var logo = WriteableBitmap.Decode(AssetLoader.Open(new Uri("avares://v2pher/Assets/logo.png")));
            using (var buffer = logo.Lock())
            {
                // Four bytes a pixel; which of them is red depends on the format the picture was decoded to
                var blueFirst = buffer.Format == PixelFormat.Bgra8888;
                if (!blueFirst && buffer.Format != PixelFormat.Rgba8888)
                {
                    return null;
                }
                var row = new byte[buffer.Size.Width * 4];
                for (var y = 0; y < buffer.Size.Height; y++)
                {
                    var line = buffer.Address + (y * buffer.RowBytes);
                    System.Runtime.InteropServices.Marshal.Copy(line, row, 0, row.Length);
                    for (var x = 0; x < row.Length; x += 4)
                    {
                        var alpha = row[x + 3];
                        if (alpha == 0)
                        {
                            continue;
                        }
                        // The stored values are multiplied by the alpha; work on the plain colour
                        double Plain(byte value) => Math.Min(255.0, value * 255.0 / alpha);
                        var red = Plain(row[blueFirst ? x + 2 : x]);
                        var green = Plain(row[x + 1]);
                        var blue = Plain(row[blueFirst ? x : x + 2]);
                        var light = Math.Max(red, Math.Max(green, blue)) / 255.0;
                        red += colour.R * (1 - light);
                        green += colour.G * (1 - light);
                        blue += colour.B * (1 - light);
                        byte Stored(double value) => (byte)Math.Clamp(Math.Round(Math.Min(255.0, value) * alpha / 255.0), 0, 255);
                        row[blueFirst ? x + 2 : x] = Stored(red);
                        row[x + 1] = Stored(green);
                        row[blueFirst ? x : x + 2] = Stored(blue);
                    }
                    System.Runtime.InteropServices.Marshal.Copy(row, 0, line, row.Length);
                }
            }

            using var stream = new MemoryStream();
            logo.Save(stream);
            stream.Position = 0;
            var icon = new WindowIcon(stream);
            _statusIcons[StatusIcon] = icon;
            return icon;
        }
        catch (Exception ex)
        {
            Logging.SaveLog("StatusAppIcon", ex);
            return null;
        }
    }

    public static WindowIcon GetAppIcon(ESysProxyType sysProxyType)
    {
        // v2pher: the icon follows the connection, not the system proxy setting
        if (StatusAppIcon() is { } status)
        {
            return status;
        }

        var index = (int)sysProxyType + 1;
        var fileName = Utils.GetPath($"NotifyIcon{index}.ico");
        if (File.Exists(fileName))
        {
            return new(fileName);
        }

        var uri = new Uri(Path.Combine(Global.AvaAssets, $"NotifyIcon{index}.ico"));
        using var bitmap = new Bitmap(AssetLoader.Open(uri));
        return new(bitmap);
    }
}
