using Avalonia.Data.Converters;

namespace v2rayN.Desktop.Converters;

public class DelayColorConverter : IValueConverter
{
    public object? Convert(object? value, Type targetType, object? parameter, CultureInfo culture)
    {
        var delay = value.ToString().ToInt();

        return delay switch
        {
            // v2pher: the colours of the Home screen, readable on the dark ground
            <= 0 => new SolidColorBrush(Color.Parse("#FF5A36")),
            <= 500 => new SolidColorBrush(Color.Parse("#35E07A")),
            _ => new SolidColorBrush(Color.Parse("#E0B035"))
        };
    }

    public object? ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture)
    {
        return null;
    }
}
