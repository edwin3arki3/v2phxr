using System.Runtime.InteropServices;
using Avalonia.Data.Converters;

namespace v2rayN.Desktop.Converters;

/// <summary>
/// v2pher: the icon of a program file, for the Excluded apps page. On Windows the icon is the one Explorer shows for
/// the file; elsewhere, or when the file cannot be read, there is none and the page shows the app's initial instead.
/// </summary>
public sealed class ExeIconConverter : IValueConverter
{
    /// <summary>The path of a program file to its icon, or null.</summary>
    public static readonly ExeIconConverter Icon = new(false);

    /// <summary>The path of a program file to whether it has an icon to show.</summary>
    public static readonly ExeIconConverter HasIcon = new(true);

    private static readonly Dictionary<string, Bitmap?> _cache = new(StringComparer.OrdinalIgnoreCase);
    private readonly bool _asFlag;

    private ExeIconConverter(bool asFlag)
    {
        _asFlag = asFlag;
    }

    public object? Convert(object? value, Type targetType, object? parameter, CultureInfo culture)
    {
        var bitmap = Get(value as string);
        return _asFlag ? bitmap != null : bitmap;
    }

    public object? ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture)
    {
        return null;
    }

    private static Bitmap? Get(string? path)
    {
        if (string.IsNullOrEmpty(path) || !OperatingSystem.IsWindows())
        {
            return null;
        }
        lock (_cache)
        {
            if (_cache.TryGetValue(path, out var cached))
            {
                return cached;
            }
            Bitmap? bitmap = null;
            try
            {
                if (File.Exists(path))
                {
                    bitmap = Load(path);
                }
            }
            catch
            {
            }
            _cache[path] = bitmap;
            return bitmap;
        }
    }

    [SupportedOSPlatform("windows")]
    private static Bitmap? Load(string path)
    {
        var info = new SHFILEINFO();
        var result = SHGetFileInfo(path, 0, ref info, (uint)Marshal.SizeOf<SHFILEINFO>(), ShgfiIcon | ShgfiLargeIcon);
        if (result == IntPtr.Zero || info.hIcon == IntPtr.Zero)
        {
            return null;
        }

        var color = IntPtr.Zero;
        var mask = IntPtr.Zero;
        var screen = IntPtr.Zero;
        try
        {
            if (!GetIconInfo(info.hIcon, out var icon))
            {
                return null;
            }
            color = icon.hbmColor;
            mask = icon.hbmMask;
            if (color == IntPtr.Zero)
            {
                return null;
            }

            screen = GetDC(IntPtr.Zero);
            var header = new BITMAPINFOHEADER { biSize = (uint)Marshal.SizeOf<BITMAPINFOHEADER>() };
            if (GetDIBits(screen, color, 0, 0, null, ref header, 0) == 0 || header.biWidth <= 0 || header.biHeight == 0)
            {
                return null;
            }
            var width = header.biWidth;
            var height = Math.Abs(header.biHeight);
            if (width > 512 || height > 512)
            {
                return null;
            }

            // Ask for the pixels as 32-bit BGRA, the first row at the top.
            header.biPlanes = 1;
            header.biBitCount = 32;
            header.biCompression = 0;
            header.biHeight = -height;
            header.biSizeImage = 0;
            var pixels = new byte[width * height * 4];
            if (GetDIBits(screen, color, 0, (uint)height, pixels, ref header, 0) == 0)
            {
                return null;
            }

            // An old icon has no alpha at all; show it opaque rather than invisible.
            var anyAlpha = false;
            for (var i = 3; i < pixels.Length; i += 4)
            {
                if (pixels[i] != 0)
                {
                    anyAlpha = true;
                    break;
                }
            }
            if (!anyAlpha)
            {
                for (var i = 3; i < pixels.Length; i += 4)
                {
                    pixels[i] = 255;
                }
            }

            var bitmap = new WriteableBitmap(new PixelSize(width, height), new Vector(96, 96), PixelFormat.Bgra8888, AlphaFormat.Unpremul);
            using (var buffer = bitmap.Lock())
            {
                var rowBytes = width * 4;
                for (var y = 0; y < height; y++)
                {
                    Marshal.Copy(pixels, y * rowBytes, buffer.Address + (y * buffer.RowBytes), rowBytes);
                }
            }
            return bitmap;
        }
        finally
        {
            if (screen != IntPtr.Zero)
            {
                _ = ReleaseDC(IntPtr.Zero, screen);
            }
            if (color != IntPtr.Zero)
            {
                DeleteObject(color);
            }
            if (mask != IntPtr.Zero)
            {
                DeleteObject(mask);
            }
            DestroyIcon(info.hIcon);
        }
    }

    private const uint ShgfiIcon = 0x100;
    private const uint ShgfiLargeIcon = 0x0;

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    private struct SHFILEINFO
    {
        public IntPtr hIcon;
        public int iIcon;
        public uint dwAttributes;

        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 260)]
        public string szDisplayName;

        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 80)]
        public string szTypeName;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct ICONINFO
    {
        public int fIcon;
        public int xHotspot;
        public int yHotspot;
        public IntPtr hbmMask;
        public IntPtr hbmColor;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct BITMAPINFOHEADER
    {
        public uint biSize;
        public int biWidth;
        public int biHeight;
        public ushort biPlanes;
        public ushort biBitCount;
        public uint biCompression;
        public uint biSizeImage;
        public int biXPelsPerMeter;
        public int biYPelsPerMeter;
        public uint biClrUsed;
        public uint biClrImportant;
    }

    [DllImport("shell32.dll", CharSet = CharSet.Unicode)]
    private static extern IntPtr SHGetFileInfo(string pszPath, uint dwFileAttributes, ref SHFILEINFO psfi, uint cbFileInfo, uint uFlags);

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool GetIconInfo(IntPtr hIcon, out ICONINFO piconinfo);

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool DestroyIcon(IntPtr hIcon);

    [DllImport("gdi32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool DeleteObject(IntPtr hObject);

    [DllImport("user32.dll")]
    private static extern IntPtr GetDC(IntPtr hWnd);

    [DllImport("user32.dll")]
    private static extern int ReleaseDC(IntPtr hWnd, IntPtr hDC);

    [DllImport("gdi32.dll")]
    private static extern int GetDIBits(IntPtr hdc, IntPtr hbmp, uint uStartScan, uint cScanLines, byte[]? lpvBits, ref BITMAPINFOHEADER lpbi, uint uUsage);
}
