using System.Diagnostics;

namespace v2rayN.Desktop.Controls;

/// <summary>
/// v2pher: the globe of the Home screen, drawn by hand: land as dots, a tick bezel, three orbits with satellites,
/// lanes between cities, and the route from the user's country to the server's, styled by the connection state.
/// The globe turns to face the route. It is a picture of the connection, not a map to measure on.
/// </summary>
public class GlobeControl : Control
{
    private static readonly Color Ink = Color.Parse("#EDEBE6");
    private static readonly Color Dim = Color.Parse("#6F6C66");
    private static readonly Color Green = Color.Parse("#35E07A");
    private static readonly Color Red = Color.Parse("#FF5A36");
    private static readonly Color Yellow = Color.Parse("#FFD21F");
    private static readonly Color Ground = Color.Parse("#0B0B0C");

    private static readonly (double Lat, double Lon)[] Cities =
    [
        (43.7, -79.4), (40.7, -74), (51.5, -0.1), (50.1, 8.7), (64.1, -21.9), (38.7, -9.1), (41, 29), (6.5, 3.4),
        (25.8, -80.2), (59.3, 18.1), (55.8, 37.6), (30, 31.2), (14.7, -17.4), (25.2, 55.3), (19.1, 72.9), (1.35, 103.8),
        (35.7, 139.7), (-33.9, 151.2), (-23.5, -46.6), (34, -118.2), (-26.2, 28), (22.3, 114.2),
        (52.5, 13.4), (48.9, 2.35), (35.7, 51.4), (24.7, 46.7), (28.6, 77.2), (13.7, 100.5), (37.6, 127), (-6.2, 106.8),
        (19.4, -99.1), (4.7, -74.1), (-34.6, -58.4), (-1.3, 36.8), (60.2, 24.9), (47.6, -122.3), (41.9, -87.6), (-36.8, 174.8),
    ];

    private static readonly (int A, int B)[] Lanes =
    [
        (1, 2), (2, 3), (0, 4), (4, 9), (8, 5), (5, 7), (3, 11), (10, 2), (12, 1), (6, 3), (9, 10), (8, 12), (4, 2),
        (13, 6), (14, 13), (15, 14), (16, 21), (21, 15), (17, 15), (18, 12), (19, 1), (20, 7), (19, 16), (20, 14),
        (22, 23), (22, 10), (23, 5), (24, 6), (24, 13), (25, 11), (26, 14), (26, 27), (27, 15), (28, 16), (28, 21),
        (29, 15), (29, 17), (30, 19), (30, 8), (31, 30), (31, 18), (32, 18), (33, 20), (33, 11), (34, 9), (34, 10),
        (35, 19), (35, 36), (36, 1), (36, 0), (37, 17), (24, 22), (13, 26), (2, 22), (24, 26), (25, 33), (28, 35),
    ];

    private readonly double[] _dotSinLat;
    private readonly double[] _dotCosLat;
    private readonly double[] _dotLon;
    private bool _running;
    private bool _faced;

    // The user's own view: once the globe is dragged or zoomed it stops turning to face the route by itself, until
    // the view is reset (a double click) or the connection changes.
    private bool _userView;
    private double _zoom = 1;
    private double _zoomTarget = 1;
    private double _spin;
    private bool _pressed;
    private bool _dragged;
    private Point _pressAt;
    private Point _lastAt;
    private double _lastMoveTime;

    /// <summary>A country the user has servers in, as the globe marks it.</summary>
    public sealed record Place(CountryInfo Country, int Count, bool InUse);

    private IReadOnlyList<Place> _places = [];

    // The countries a chain goes through before its exit, in order, each with its flag; empty for a single server
    private IReadOnlyList<(CountryInfo Country, IImage? Flag)> _via = [];
    private readonly List<int> _legEnds = [];
    private readonly List<(Point At, CountryInfo Country, IImage? Flag, int Number)> _viaPoints = [];

    // The legs before the last each have a colour of their own; the last leg has the colour of the state
    private static readonly Color[] LegColours = [Color.Parse("#5CC8FF"), Color.Parse("#B08CFF"), Color.Parse("#FFB45C")];

    private static Color LegColour(int leg)
    {
        return LegColours[leg % LegColours.Length];
    }

    /// <summary>The hops of a chain before its exit. The route is drawn through them, one leg after the other.</summary>
    public void SetVia(IReadOnlyList<(CountryInfo Country, IImage? Flag)> via)
    {
        if (via.Select(v => v.Country.Code).SequenceEqual(_via.Select(v => v.Country.Code)))
        {
            return;
        }
        _via = via;
        _cacheKey = string.Empty;
        InvalidateVisual();
    }

    private static double Apart((double Lat, double Lon) a, (double Lat, double Lon) b)
    {
        var u = Unit(a.Lat, a.Lon);
        var v = Unit(b.Lat, b.Lon);
        return Math.Acos(Math.Clamp((u.X * v.X) + (u.Y * v.Y) + (u.Z * v.Z), -1, 1));
    }
    private readonly List<(Point At, Place Place)> _placePoints = [];

    /// <summary>The user clicked the marker of a country with servers.</summary>
    public event Action<Place>? PlaceClicked;

    /// <summary>The countries the user has servers in, each with how many.</summary>
    public void SetPlaces(IReadOnlyList<Place> places)
    {
        var same = places.Count == _places.Count
            && places.Zip(_places).All(pair => pair.First.Country.Code == pair.Second.Country.Code && pair.First.Count == pair.Second.Count && pair.First.InUse == pair.Second.InUse);
        if (!same)
        {
            _places = places;
            InvalidateVisual();
        }
    }

    /// <summary>Back to the view the globe chooses itself: facing the route, at its ordinary size.</summary>
    public void ResetView()
    {
        _userView = false;
        _zoomTarget = 1;
        _spin = 0;
        Face();
    }

    /// <summary>Turns to a country and comes closer, as a click on its marker does.</summary>
    public void LookAt(CountryInfo country)
    {
        if (!country.HasLocation)
        {
            return;
        }
        _userView = true;
        _spin = 0;
        _latTarget = Math.Clamp(country.Latitude, -70, 70) * Math.PI / 180;
        _lonTarget = country.Longitude * Math.PI / 180;
        _zoomTarget = Math.Max(_zoomTarget, 1.7);
    }

    private double RadiusFor(Size size)
    {
        return Math.Max(60, (Math.Min(size.Width, size.Height) / 2) - 26) * _zoom;
    }

    protected override void OnPointerPressed(PointerPressedEventArgs e)
    {
        base.OnPointerPressed(e);
        if (!e.GetCurrentPoint(this).Properties.IsLeftButtonPressed)
        {
            return;
        }
        if (e.ClickCount >= 2)
        {
            ResetView();
            return;
        }
        _pressed = true;
        _dragged = false;
        _pressAt = _lastAt = e.GetPosition(this);
        _lastMoveTime = _clock.Elapsed.TotalSeconds;
        _spin = 0;
        e.Pointer.Capture(this);
    }

    protected override void OnPointerMoved(PointerEventArgs e)
    {
        base.OnPointerMoved(e);
        var at = e.GetPosition(this);
        if (!_pressed)
        {
            // A hand over a marker that can be clicked
            Cursor = PlaceAt(at) != null ? new Cursor(StandardCursorType.Hand) : Cursor.Default;
            return;
        }
        if (!_dragged && Math.Abs(at.X - _pressAt.X) + Math.Abs(at.Y - _pressAt.Y) < 5)
        {
            return;
        }
        _dragged = true;
        _userView = true;
        var radius = RadiusFor(Bounds.Size);
        var dx = at.X - _lastAt.X;
        var dy = at.Y - _lastAt.Y;
        // The surface follows the hand: a drag to the right brings what is to the west into view
        _lonTarget = _lon0 -= dx / radius;
        _latTarget = _lat0 = Math.Clamp(_lat0 + (dy / radius), -1.35, 1.35);
        var now = _clock.Elapsed.TotalSeconds;
        var dt = Math.Max(0.004, now - _lastMoveTime);
        _spin = Math.Clamp(-dx / radius / dt, -6, 6);
        _lastMoveTime = now;
        _lastAt = at;
    }

    protected override void OnPointerReleased(PointerReleasedEventArgs e)
    {
        base.OnPointerReleased(e);
        if (!_pressed)
        {
            return;
        }
        _pressed = false;
        e.Pointer.Capture(null);
        if (_dragged)
        {
            // Let go while moving: it keeps turning and slows down. Let go while still: it stays.
            if (_clock.Elapsed.TotalSeconds - _lastMoveTime > 0.12)
            {
                _spin = 0;
            }
            return;
        }
        _spin = 0;
        if (PlaceAt(e.GetPosition(this)) is { } place)
        {
            LookAt(place.Country);
            PlaceClicked?.Invoke(place);
        }
    }

    protected override void OnPointerWheelChanged(PointerWheelEventArgs e)
    {
        base.OnPointerWheelChanged(e);
        _userView = true;
        _zoomTarget = Math.Clamp(_zoomTarget * (e.Delta.Y > 0 ? 1.18 : 1 / 1.18), 1, 4);
        e.Handled = true;
    }

    private Place? PlaceAt(Point at)
    {
        Place? best = null;
        var bestDistance = 28.0;
        foreach (var (point, place) in _placePoints)
        {
            var distance = Math.Sqrt(((point.X - at.X) * (point.X - at.X)) + ((point.Y - at.Y) * (point.Y - at.Y)));
            if (distance < bestDistance)
            {
                bestDistance = distance;
                best = place;
            }
        }
        return best;
    }
    private double _latTarget = 46 * Math.PI / 180;
    private double _lonTarget = -22 * Math.PI / 180;
    private double _lastFrame;
    private readonly Stopwatch _clock = Stopwatch.StartNew();
    private readonly Typeface _mono = new(new FontFamily("avares://v2pher/Assets/Fonts#Geist Mono"), FontStyle.Normal, FontWeight.Medium);

    private EHomeState _state = EHomeState.Off;
    private CountryInfo? _server;
    private CountryInfo? _you;
    private IImage? _flag;
    private IImage? _youFlag;
    private bool _leak;

    private double _lat0 = 46 * Math.PI / 180;
    private double _lon0 = -22 * Math.PI / 180;

    // Rebuilt when the size or the facing of the globe changes.
    private string _cacheKey = string.Empty;
    private Geometry? _graticule;
    private readonly Geometry?[] _land = new Geometry?[3];
    private readonly List<Point[]> _lanePoints = [];
    private Point[] _route = [];
    private Point? _serverPoint;
    private Point? _youPoint;

    public GlobeControl()
    {
        var data = GlobeData.LandDots;
        var count = data.Length / 2;
        _dotSinLat = new double[count];
        _dotCosLat = new double[count];
        _dotLon = new double[count];
        for (var i = 0; i < count; i++)
        {
            var lat = data[i * 2] / 10.0 * Math.PI / 180;
            _dotSinLat[i] = Math.Sin(lat);
            _dotCosLat[i] = Math.Cos(lat);
            _dotLon[i] = data[(i * 2) + 1] / 10.0 * Math.PI / 180;
        }
    }

    /// <summary>One frame of the display: turn a step towards the facing asked for, and draw. Then ask for the next.</summary>
    private void Frame(TimeSpan _)
    {
        if (!_running)
        {
            return;
        }
        var now = _clock.Elapsed.TotalSeconds;
        var elapsed = Math.Clamp(now - _lastFrame, 0, 0.1);
        _lastFrame = now;
        if (IsEffectivelyVisible)
        {
            Turn(elapsed);
            InvalidateVisual();
        }
        TopLevel.GetTopLevel(this)?.RequestAnimationFrame(Frame);
    }

    /// <summary>Eases the facing towards its target; fast at first, slow at the end.</summary>
    private void Turn(double elapsed)
    {
        // The size eases to what the wheel asked for
        if (Math.Abs(_zoomTarget - _zoom) > 0.001)
        {
            _zoom += (_zoomTarget - _zoom) * (1 - Math.Exp(-elapsed * 9));
        }
        else
        {
            _zoom = _zoomTarget;
        }
        // A flick keeps the globe turning, slower and slower
        if (!_pressed && Math.Abs(_spin) > 0.01)
        {
            _lon0 += _spin * elapsed;
            _lonTarget = _lon0;
            _spin *= Math.Exp(-elapsed * 2.2);
            return;
        }
        if (_pressed)
        {
            return;
        }
        var dLat = _latTarget - _lat0;
        var dLon = _lonTarget - _lon0;
        // The short way round
        dLon = Math.IEEERemainder(dLon, 2 * Math.PI);
        if (Math.Abs(dLat) < 0.0006 && Math.Abs(dLon) < 0.0006)
        {
            _lat0 = _latTarget;
            _lon0 = _lonTarget;
            return;
        }
        var share = 1 - Math.Exp(-elapsed * 4.2);
        _lat0 += dLat * share;
        _lon0 += dLon * share;
    }

    /// <summary>What the globe shows: the state of the connection, the server's country and the user's, when known.</summary>
    public void SetScene(EHomeState state, CountryInfo? server, CountryInfo? you, IImage? flag, bool leak = false, IImage? youFlag = null)
    {
        if (state != _state || server?.Code != _server?.Code)
        {
            // A new connection, or the end of one: the globe goes back to showing it
            _userView = false;
            _zoomTarget = 1;
            _spin = 0;
        }
        _state = state;
        _youFlag = youFlag;
        _leak = leak;
        _server = server is { HasLocation: true } ? server : null;
        _you = you is { HasLocation: true } ? you : null;
        _flag = flag;
        Face();
        InvalidateVisual();
    }

    protected override void OnAttachedToVisualTree(VisualTreeAttachmentEventArgs e)
    {
        base.OnAttachedToVisualTree(e);
        _running = true;
        _lastFrame = _clock.Elapsed.TotalSeconds;
        TopLevel.GetTopLevel(this)?.RequestAnimationFrame(Frame);
    }

    protected override void OnDetachedFromVisualTree(VisualTreeAttachmentEventArgs e)
    {
        _running = false;
        base.OnDetachedFromVisualTree(e);
    }

    /// <summary>Turns the globe so that the route, or what is known of it, faces the viewer.</summary>
    private void Face()
    {
        double lat, lon;
        if (_server != null && _you != null)
        {
            var a = Unit(_server.Latitude, _server.Longitude);
            var b = Unit(_you.Latitude, _you.Longitude);
            var dot = (a.X * b.X) + (a.Y * b.Y) + (a.Z * b.Z);
            if (dot > -0.85)
            {
                var x = a.X + b.X;
                var y = a.Y + b.Y;
                var z = a.Z + b.Z;
                // Halfway round in longitude, but at the latitude of the two places: the middle of the great circle
                // between them can lie far to the north, and a view from the pole is hard to read.
                lat = (_server.Latitude + _you.Latitude) / 2;
                lon = Math.Atan2(y, x) * 180 / Math.PI;
            }
            else
            {
                lat = _server.Latitude;
                lon = _server.Longitude;
            }
        }
        else if (_server != null)
        {
            lat = _server.Latitude;
            lon = _server.Longitude;
        }
        else if (_you != null)
        {
            lat = _you.Latitude;
            lon = _you.Longitude - 25;
        }
        else
        {
            lat = 38;
            lon = 10;
        }

        // Look a little from above, so that the route arcs over the middle of the disc.
        lat = Math.Clamp(lat + 6, -50, 55);
        if (_userView && _faced)
        {
            // The user is looking somewhere of their own choosing
            return;
        }
        _latTarget = lat * Math.PI / 180;
        _lonTarget = lon * Math.PI / 180;
        if (!_faced)
        {
            // The first scene is shown as it is; later ones are turned to.
            _faced = true;
            _lat0 = _latTarget;
            _lon0 = _lonTarget;
        }
    }

    private static (double X, double Y, double Z) Unit(double lat, double lon)
    {
        var la = lat * Math.PI / 180;
        var lo = lon * Math.PI / 180;
        return (Math.Cos(la) * Math.Cos(lo), Math.Cos(la) * Math.Sin(lo), Math.Sin(la));
    }

    /// <summary>A point of the sphere on the unit disc: x right, y up, z towards the viewer.</summary>
    private (double X, double Y, double Z) Project(double sinLat, double cosLat, double lon)
    {
        var dl = lon - _lon0;
        var sin0 = Math.Sin(_lat0);
        var cos0 = Math.Cos(_lat0);
        var cosDl = Math.Cos(dl);
        return (cosLat * Math.Sin(dl), (cos0 * sinLat) - (sin0 * cosLat * cosDl), (sin0 * sinLat) + (cos0 * cosLat * cosDl));
    }

    private (double X, double Y, double Z) ProjectDeg(double lat, double lon)
    {
        var la = lat * Math.PI / 180;
        return Project(Math.Sin(la), Math.Cos(la), lon * Math.PI / 180);
    }

    /// <summary>The great-circle arc from a to b, lifted off the surface in the middle; null when part of it is behind.</summary>
    private Point[]? Arc((double Lat, double Lon) a, (double Lat, double Lon) b, double lift, int steps, Point center, double radius)
    {
        var va = Unit(a.Lat, a.Lon);
        var vb = Unit(b.Lat, b.Lon);
        var dot = Math.Clamp((va.X * vb.X) + (va.Y * vb.Y) + (va.Z * vb.Z), -1, 1);
        var omega = Math.Acos(dot);
        if (omega < 0.01)
        {
            return null;
        }
        var points = new Point[steps + 1];
        for (var i = 0; i <= steps; i++)
        {
            var t = (double)i / steps;
            var s1 = Math.Sin((1 - t) * omega) / Math.Sin(omega);
            var s2 = Math.Sin(t * omega) / Math.Sin(omega);
            var x = (s1 * va.X) + (s2 * vb.X);
            var y = (s1 * va.Y) + (s2 * vb.Y);
            var z = (s1 * va.Z) + (s2 * vb.Z);
            var lat = Math.Asin(Math.Clamp(z, -1, 1));
            var lon = Math.Atan2(y, x);
            var p = Project(Math.Sin(lat), Math.Cos(lat), lon);
            if (p.Z < 0.02)
            {
                return null;
            }
            var h = 1 + (lift * Math.Sin(Math.PI * t));
            points[i] = new Point(center.X + (radius * h * p.X), center.Y - (radius * h * p.Y));
        }
        return points;
    }

    private void Rebuild(Point center, double radius)
    {
        var key = FormattableString.Invariant($"{center.X:0.0}|{center.Y:0.0}|{radius:0.0}|{_lat0:0.000}|{_lon0:0.000}|{_server?.Code}|{_you?.Code}");
        if (key == _cacheKey)
        {
            return;
        }
        _cacheKey = key;

        // Land
        var groups = new[] { new GeometryGroup(), new GeometryGroup(), new GeometryGroup() };
        double[] sizes = [1.5, 1.25, 1.0];
        for (var i = 0; i < _dotLon.Length; i++)
        {
            var p = Project(_dotSinLat[i], _dotCosLat[i], _dotLon[i]);
            if (p.Z <= 0.03)
            {
                continue;
            }
            var bucket = p.Z > 0.7 ? 0 : (p.Z > 0.35 ? 1 : 2);
            var r = sizes[bucket];
            groups[bucket].Children.Add(new EllipseGeometry(new Rect(center.X + (radius * p.X) - r, center.Y - (radius * p.Y) - r, r * 2, r * 2)));
        }
        for (var i = 0; i < 3; i++)
        {
            _land[i] = groups[i];
        }

        // Graticule
        var lines = new GeometryGroup();
        void Run(IEnumerable<(double Lat, double Lon)> path)
        {
            var current = new List<Point>();
            foreach (var (lat, lon) in path)
            {
                var p = ProjectDeg(lat, lon);
                if (p.Z > 0)
                {
                    current.Add(new Point(center.X + (radius * p.X), center.Y - (radius * p.Y)));
                }
                else
                {
                    if (current.Count > 1)
                    {
                        lines.Children.Add(new PolylineGeometry(current.ToArray(), false));
                    }
                    current.Clear();
                }
            }
            if (current.Count > 1)
            {
                lines.Children.Add(new PolylineGeometry(current.ToArray(), false));
            }
        }
        for (var lon = -180; lon < 180; lon += 30)
        {
            var meridian = lon;
            Run(Enumerable.Range(0, 31).Select(i => (-90.0 + (i * 6), (double)meridian)));
        }
        for (var lat = -60; lat <= 60; lat += 30)
        {
            var parallel = lat;
            Run(Enumerable.Range(0, 61).Select(i => ((double)parallel, -180.0 + (i * 6))));
        }
        _graticule = lines;

        // Lanes
        _lanePoints.Clear();
        foreach (var (a, b) in Lanes)
        {
            if (Arc(Cities[a], Cities[b], 0.16, 24, center, radius) is { } arc)
            {
                _lanePoints.Add(arc);
            }
        }

        // Route and markers
        _serverPoint = Visible(_server, center, radius);
        var youAt = _you == null ? ((double Lat, double Lon)?)null : (_you.Latitude, _you.Longitude);
        var lift = 0.3;
        if (_server != null && youAt is { } at)
        {
            // You and the server in the same place (the same country, or a server next door): the two markers would
            // sit on each other and there would be no link to see. "You" is drawn a little to the south-west, and the
            // link between them is a short, low arc.
            var a = Unit(at.Lat, at.Lon);
            var b = Unit(_server.Latitude, _server.Longitude);
            var apart = Math.Acos(Math.Clamp((a.X * b.X) + (a.Y * b.Y) + (a.Z * b.Z), -1, 1));
            if (apart < 0.09)
            {
                youAt = (Math.Clamp(_server.Latitude - 4.5, -80, 80), _server.Longitude - 7);
                apart = 0.13;
            }
            lift = Math.Clamp(apart * 0.55, 0.07, 0.3);
        }
        _youPoint = null;
        if (youAt is { } shown)
        {
            var p = ProjectDeg(shown.Lat, shown.Lon);
            _youPoint = p.Z > 0.05 ? new Point(center.X + (radius * p.X), center.Y - (radius * p.Y)) : null;
        }
        // The route: from you, through each hop of a chain, to the exit. One line for the lights to travel, with the
        // end of each leg remembered so that each can have its own colour.
        _route = [];
        _legEnds.Clear();
        _viaPoints.Clear();
        if (_server != null && youAt is { } from && _serverPoint != null && _youPoint != null)
        {
            var exit = (_server.Latitude, _server.Longitude);
            var nodes = new List<(double Lat, double Lon)> { from };
            var number = 1;
            foreach (var (hop, hopFlag) in _via)
            {
                var hopAt = (hop.Latitude, hop.Longitude);
                if (!hop.HasLocation || Apart(nodes[^1], hopAt) < 0.03)
                {
                    number++;
                    continue;
                }
                nodes.Add(hopAt);
                var seen = ProjectDeg(hop.Latitude, hop.Longitude);
                if (seen.Z > 0.05)
                {
                    _viaPoints.Add((new Point(center.X + (radius * seen.X), center.Y - (radius * seen.Y)), hop, hopFlag, number));
                }
                number++;
            }
            if (nodes.Count == 1 || Apart(nodes[^1], exit) >= 0.03)
            {
                nodes.Add(exit);
            }

            var all = new List<Point>();
            for (var i = 0; i + 1 < nodes.Count; i++)
            {
                var legLift = nodes.Count == 2 ? lift : Math.Clamp(Apart(nodes[i], nodes[i + 1]) * 0.55, 0.07, 0.3);
                if (Arc(nodes[i], nodes[i + 1], legLift, 48, center, radius) is not { } leg)
                {
                    // Part of the way is round the back of the globe: no route rather than half of one
                    all.Clear();
                    _legEnds.Clear();
                    break;
                }
                all.AddRange(i == 0 ? leg : leg.Skip(1));
                _legEnds.Add(all.Count - 1);
            }
            _route = all.ToArray();
        }
    }

    private Point? Visible(CountryInfo? country, Point center, double radius)
    {
        if (country == null)
        {
            return null;
        }
        var p = ProjectDeg(country.Latitude, country.Longitude);
        return p.Z > 0.05 ? new Point(center.X + (radius * p.X), center.Y - (radius * p.Y)) : null;
    }

    private static IBrush Paint(Color color, double opacity = 1)
    {
        return new SolidColorBrush(color, opacity);
    }

    private static Pen DashPen(Color color, double thickness, double dash, double gap, double offset, double opacity = 1)
    {
        return new Pen(Paint(color, opacity), thickness)
        {
            LineCap = PenLineCap.Round,
            DashStyle = new DashStyle([dash / thickness, gap / thickness], offset / thickness),
        };
    }

    public override void Render(DrawingContext context)
    {
        base.Render(context);

        var bounds = Bounds;
        if (bounds.Width < 80 || bounds.Height < 80)
        {
            return;
        }
        // The whole of the control takes the pointer, not only where something is drawn
        context.FillRectangle(Brushes.Transparent, new Rect(bounds.Size));
        var radius = RadiusFor(bounds.Size);
        var center = new Point(bounds.Width / 2, bounds.Height / 2);
        var time = _clock.Elapsed.TotalSeconds;
        Rebuild(center, radius);

        var accent = _state switch
        {
            EHomeState.On => _leak ? Yellow : Green,
            EHomeState.Failed => Red,
            EHomeState.Off => Dim,
            _ => Ink,
        };

        // The disc
        context.DrawEllipse(Paint(Color.Parse("#121213")), new Pen(Paint(Color.Parse("#343437")), 1), center, radius, radius);

        // The bezel: ticks that turn slowly
        var tick = new Pen(Paint(Color.Parse("#3D3D40")), 1);
        const int ticks = 180;
        for (var i = 0; i < ticks; i++)
        {
            var angle = (i * 2 * Math.PI / ticks) + (time * 0.02);
            var inner = radius + (i % 15 == 0 ? 7 : 10);
            var outer = radius + (i % 15 == 0 ? 18 : 15);
            var cos = Math.Cos(angle);
            var sin = Math.Sin(angle);
            context.DrawLine(tick, new Point(center.X + (inner * cos), center.Y + (inner * sin)), new Point(center.X + (outer * cos), center.Y + (outer * sin)));
        }

        // The orbits, each with a satellite
        DrawOrbit(context, center, radius + 34, 0.26, -22, time * 0.14, Ink);
        DrawOrbit(context, center, radius + 58, 0.40, 16, -time * 0.10, Color.Parse("#9B9891"));
        DrawOrbit(context, center, radius + 80, 0.18, 68, time * 0.08, Ink);
        DrawOrbit(context, center, radius + 46, 0.55, -58, -time * 0.06, Color.Parse("#9B9891"));

        // The grid and the land
        if (_graticule != null)
        {
            context.DrawGeometry(null, new Pen(Paint(Color.Parse("#1D1D1F")), 1), _graticule);
        }
        double[] opacities = [0.82, 0.5, 0.26];
        for (var i = 2; i >= 0; i--)
        {
            if (_land[i] != null)
            {
                context.DrawGeometry(Paint(Ink, opacities[i]), null, _land[i]!);
            }
        }

        // The lanes; every third one carries packets
        var lane = new Pen(Paint(Color.Parse("#8A8780"), 0.36), 1);
        for (var i = 0; i < _lanePoints.Count; i++)
        {
            var geometry = new PolylineGeometry(_lanePoints[i], false);
            context.DrawGeometry(null, lane, geometry);
            if (i % 2 == 0)
            {
                // Packets, each lane at its own pace and from its own start
                context.DrawGeometry(null, DashPen(Ink, 1.4, 2, 18 + (i % 5 * 3), (-time * (10 + (i % 4 * 3))) - (i * 7), 0.85), geometry);
            }
        }

        DrawPlaces(context, center, radius);
        DrawRoute(context, accent, time);
        DrawMarkers(context, accent, time, center);
    }

    private static void DrawOrbit(DrawingContext context, Point center, double a, double squash, double tiltDegrees, double phase, Color satellite)
    {
        var rotation = Matrix.CreateTranslation(-center.X, -center.Y) * Matrix.CreateRotation(tiltDegrees * Math.PI / 180) * Matrix.CreateTranslation(center.X, center.Y);
        using (context.PushTransform(rotation))
        {
            var b = a * squash;
            context.DrawEllipse(null, new Pen(Paint(Color.Parse("#343437")), 1), center, a, b);
            var x = center.X + (a * Math.Cos(phase));
            var y = center.Y + (b * Math.Sin(phase));
            context.DrawRectangle(Paint(satellite), null, new Rect(x - 3, y - 3, 6, 6));
        }
    }

    private void DrawRoute(DrawingContext context, Color accent, double time)
    {
        if (_route.Length < 2)
        {
            return;
        }
        var geometry = new PolylineGeometry(_route, false);
        switch (_state)
        {
            case EHomeState.On:
                // The link: a soft glow, a steady line, and light travelling along it. Bright pulses run from you to
                // the server, what you send; fainter ones run back, what you receive.
                if (_legEnds.Count > 1)
                {
                    // A chain: each leg in its own colour, the last in the colour of the state
                    var start = 0;
                    for (var leg = 0; leg < _legEnds.Count; leg++)
                    {
                        var end = _legEnds[leg];
                        var colour = leg == _legEnds.Count - 1 ? accent : LegColour(leg);
                        var part = new PolylineGeometry(_route[start..(end + 1)], false);
                        context.DrawGeometry(null, new Pen(Paint(colour, 0.18), 10) { LineCap = PenLineCap.Round }, part);
                        context.DrawGeometry(null, new Pen(Paint(colour, 0.75), 2.4) { LineCap = PenLineCap.Round }, part);
                        start = end;
                    }
                }
                else
                {
                    context.DrawGeometry(null, new Pen(Paint(accent, 0.16), 10) { LineCap = PenLineCap.Round }, geometry);
                    context.DrawGeometry(null, new Pen(Paint(accent, 0.6), 2.4) { LineCap = PenLineCap.Round }, geometry);
                }
                for (var k = 0; k < 3; k++)
                {
                    DrawPulse(context, ((time * 0.42) + (k / 3.0)) % 1, 0.13, Ink, accent, 4.4);
                }
                for (var k = 0; k < 2; k++)
                {
                    DrawPulse(context, 1 - (((time * 0.3) + (k / 2.0) + 0.17) % 1), -0.09, accent, accent, 3);
                }
                break;

            case EHomeState.Connecting:
                context.DrawGeometry(null, DashPen(Ink, 1.6, 2, 9, 0, 0.45), geometry);
                // A bright stretch that runs from the user to the server, again and again
                var head = (int)(time * 34 % (_route.Length + 10));
                var from = Math.Clamp(head - 10, 0, _route.Length - 1);
                var to = Math.Clamp(head, 0, _route.Length - 1);
                if (to > from)
                {
                    context.DrawGeometry(null, new Pen(Paint(Ink), 2.6) { LineCap = PenLineCap.Round }, new PolylineGeometry(_route[from..(to + 1)], false));
                }
                break;

            case EHomeState.Failed:
                context.DrawGeometry(null, DashPen(accent, 2.2, 2, 9, 0), geometry);
                var broken = _route[(int)(_route.Length * 0.72)];
                context.DrawRectangle(Paint(Ground), new Pen(Paint(accent), 1.5), new Rect(broken.X - 11, broken.Y - 11, 22, 22), 4, 4);
                var cross = new Pen(Paint(accent), 2) { LineCap = PenLineCap.Round };
                context.DrawLine(cross, new Point(broken.X - 4, broken.Y - 4), new Point(broken.X + 4, broken.Y + 4));
                context.DrawLine(cross, new Point(broken.X + 4, broken.Y - 4), new Point(broken.X - 4, broken.Y + 4));
                break;

            case EHomeState.Disconnecting:
                context.DrawGeometry(null, DashPen(Green, 2.2, 3, 15, 0, 0.3), geometry);
                break;

            default:
                context.DrawGeometry(null, DashPen(accent, 1.8, 2, 9, 0, 0.7), geometry);
                break;
        }
    }

    /// <summary>The point of the route at <paramref name="t" />, 0 where you are and 1 at the server.</summary>
    private Point RouteAt(double t)
    {
        var position = Math.Clamp(t, 0, 1) * (_route.Length - 1);
        var index = Math.Min((int)position, _route.Length - 2);
        var part = position - index;
        var a = _route[index];
        var b = _route[index + 1];
        return new Point(a.X + ((b.X - a.X) * part), a.Y + ((b.Y - a.Y) * part));
    }

    /// <summary>
    /// One light on the route: a bright head at <paramref name="t" /> with a tail that fades behind it. The tail is
    /// <paramref name="tail" /> of the route long and lies behind the head; a negative tail is for a light that runs
    /// from the server back to you.
    /// </summary>
    private void DrawPulse(DrawingContext context, double t, double tail, Color head, Color body, double size)
    {
        if (_route.Length < 2)
        {
            return;
        }
        const int pieces = 7;
        var previous = RouteAt(t - tail);
        for (var i = 1; i <= pieces; i++)
        {
            var share = (double)i / pieces;
            var point = RouteAt(t - (tail * (1 - share)));
            // Thin and faint at the end of the tail, full at the head
            context.DrawLine(new Pen(Paint(body, 0.12 + (0.75 * share)), 1 + (size * 0.55 * share)) { LineCap = PenLineCap.Round }, previous, point);
            previous = point;
        }
        var at = RouteAt(t);
        context.DrawEllipse(Paint(body, 0.22), null, at, size * 2.6, size * 2.6);
        context.DrawEllipse(Paint(head), null, at, size, size);
    }

    /// <summary>
    /// A marker on every country the user has servers in, with how many: a place to click to pick one. The country
    /// connected to has the larger marker of the connection instead.
    /// </summary>
    private void DrawPlaces(DrawingContext context, Point center, double radius)
    {
        _placePoints.Clear();
        foreach (var place in _places)
        {
            if (!place.Country.HasLocation)
            {
                continue;
            }
            var p = ProjectDeg(place.Country.Latitude, place.Country.Longitude);
            if (p.Z < 0.12)
            {
                continue;
            }
            var at = new Point(center.X + (radius * p.X), center.Y - (radius * p.Y));
            if (at.X < -20 || at.Y < -20 || at.X > Bounds.Width + 20 || at.Y > Bounds.Height + 20)
            {
                continue;
            }
            _placePoints.Add((at, place));
            if (_state != EHomeState.Off
                && ((_server != null && place.Country.Code == _server.Code) || _via.Any(v => v.Country.Code == place.Country.Code)))
            {
                continue;
            }

            context.DrawEllipse(Paint(Ground), new Pen(Paint(Ink, 0.9), 2), at, 6.5, 6.5);
            // The count, in a small pill beside the marker; the country's letters with it once there is room
            var text = _zoom > 1.25 ? $"{place.Country.Code} {place.Count}" : place.Count.ToString(CultureInfo.InvariantCulture);
            var label = new FormattedText(text, CultureInfo.InvariantCulture, FlowDirection.LeftToRight, _mono, 13, Paint(Ground));
            var box = new Rect(Math.Round(at.X + 10), Math.Round(at.Y - 12), Math.Round(label.Width + 14), 24);
            context.DrawRectangle(Paint(Ink), null, box, 12, 12);
            context.DrawText(label, new Point(box.X + 7, box.Y + ((24 - label.Height) / 2)));
        }
    }

    private void DrawMarkers(DrawingContext context, Color accent, double time, Point center)
    {
        if (_youPoint is { } you)
        {
            context.DrawEllipse(Paint(Ground), new Pen(Paint(Ink), 2.5), you, 7, 7);
            // Where you are, by name and flag when it is known
            // A long country name would not fit beside the marker; its two letters do
            var name = _you == null ? "YOU" : $"YOU, {(_you.Name.Length > 12 ? _you.Code : _you.Name).ToUpperInvariant()}";
            DrawTag(context, name, _you == null ? null : _youFlag, you, you.X < center.X, _viaPoints.Count > 0 && _state != EHomeState.Off);
        }
        // The hops of a chain on the way: numbered in the order traffic takes them, each in the colour of its leg
        if (_state is EHomeState.On or EHomeState.Connecting)
        {
            foreach (var (at, country, hopFlag, number) in _viaPoints)
            {
                var colour = LegColour(number - 1);
                context.DrawEllipse(Paint(Ground), new Pen(Paint(colour), 2.5), at, 7, 7);
                context.DrawEllipse(Paint(colour), null, at, 3, 3);
                DrawTag(context, $"HOP {number}, {(country.Name.Length > 12 ? country.Code : country.Name).ToUpperInvariant()}", hopFlag, at, at.X < center.X, number % 2 == 0);
            }
        }
        if (_serverPoint is { } server && _server != null)
        {
            if (_state == EHomeState.On)
            {
                var phase = time % 2 / 2;
                context.DrawEllipse(null, new Pen(Paint(accent, 0.8 * (1 - phase)), 2), server, 9 + (phase * 24), 9 + (phase * 24));
            }
            context.DrawEllipse(Paint(accent), new Pen(Paint(Ground), 2.5), server, 8, 8);
            DrawTag(context, (_server.Name.Length > 16 ? _server.Code : _server.Name).ToUpperInvariant(), _flag, server, server.X < center.X);
        }
    }

    /// <summary>A small label beside a marker, towards the outside of the disc, with a flag before the text when there is one.</summary>
    private void DrawTag(DrawingContext context, string text, IImage? flag, Point at, bool toLeft, bool below = false)
    {
        var label = new FormattedText(text, CultureInfo.InvariantCulture, FlowDirection.LeftToRight, _mono, 13, Paint(Ink));
        const double flagHeight = 15;
        var flagWidth = flag == null ? 0 : Math.Round(flagHeight * flag.Size.Width / Math.Max(1, flag.Size.Height));
        var width = 10 + (flag == null ? 0 : flagWidth + 7) + label.Width + 10;
        const double height = 32;
        var x = toLeft ? at.X - 16 - width : at.X + 16;
        // Labels of places close together take turns above and below their markers, so that one does not hide another
        var y = below ? at.Y + 12 : at.Y - height - 10;
        // Kept inside the picture
        x = Math.Clamp(x, 4, Math.Max(4, Bounds.Width - width - 4));
        y = Math.Clamp(y, 4, Math.Max(4, Bounds.Height - height - 4));
        var box = new Rect(Math.Round(x), Math.Round(y), Math.Round(width), height);
        context.DrawRectangle(Paint(Ground), new Pen(Paint(Color.Parse("#3D3D40")), 1), box, 6, 6);
        var cursor = box.X + 10;
        if (flag != null)
        {
            context.DrawImage(flag, new Rect(cursor, box.Y + ((height - flagHeight) / 2), flagWidth, flagHeight));
            cursor += flagWidth + 7;
        }
        context.DrawText(label, new Point(cursor, box.Y + ((height - label.Height) / 2)));
    }
}
