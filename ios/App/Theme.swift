import SwiftUI

// The app's look is the system's: SF Pro at the user's text size, system colours in light and dark, standard
// lists, sheets and bars. The one thing of its own is the tint, the v2pher green, set as AccentColor in the
// asset catalog. What is left here are small helpers the screens share.

enum Flag {
    /// "DE" becomes the German flag.
    static func of(countryCode: String?) -> String? {
        guard let code = countryCode?.uppercased(), code.count == 2 else { return nil }
        var flag = ""
        for scalar in code.unicodeScalars {
            guard scalar.value >= 65, scalar.value <= 90, let symbol = UnicodeScalar(127_397 + scalar.value) else {
                return nil
            }
            flag.unicodeScalars.append(symbol)
        }
        return flag
    }

    /// The first flag written in a server's name, as subscriptions often do.
    static func inName(_ name: String) -> String? {
        let scalars = Array(name.unicodeScalars)
        guard scalars.count >= 2 else { return nil }
        for index in 0..<(scalars.count - 1) {
            let first = scalars[index].value
            let second = scalars[index + 1].value
            if (0x1F1E6...0x1F1FF).contains(first), (0x1F1E6...0x1F1FF).contains(second) {
                var flag = ""
                flag.unicodeScalars.append(scalars[index])
                flag.unicodeScalars.append(scalars[index + 1])
                return flag
            }
        }
        return nil
    }
}

enum Format {
    static func bytes(_ count: UInt64) -> String {
        ByteCountFormatter.string(fromByteCount: Int64(clamping: count), countStyle: .binary)
    }

    static func duration(_ seconds: Int) -> String {
        let s = max(0, seconds)
        return String(format: "%02d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
    }

    /// "5 min ago", in the phone's language.
    static func ago(_ date: Date) -> String {
        if Date().timeIntervalSince(date) < 60 {
            return "just now"
        }
        let formatter = RelativeDateTimeFormatter()
        formatter.unitsStyle = .short
        return formatter.localizedString(for: date, relativeTo: Date())
    }
}

/// A server's flag, or a globe when its country is not known. The same width either way, so rows line up.
struct FlagMark: View {
    let flag: String?

    var body: some View {
        Group {
            if let flag {
                Text(flag).font(.title2)
            } else {
                Image(systemName: "globe")
                    .font(.title3)
                    .foregroundStyle(.secondary)
            }
        }
        .frame(width: 34)
        .accessibilityHidden(true)
    }
}
