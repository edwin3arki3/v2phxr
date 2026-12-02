import SwiftUI

/// The excluded list as the app holds it: every change is saved at once.
@MainActor
final class ExclusionStore: ObservableObject {
    @Published var value: Exclusions {
        didSet {
            if value != oldValue {
                value.save()
            }
        }
    }

    init() {
        value = Exclusions.load()
    }

    /// Adds what was typed. Returns what is wrong with it, or nil.
    func add(_ raw: String) -> String? {
        var problems = 0
        var added = 0
        for piece in raw.split(whereSeparator: { $0 == "," || $0 == " " || $0.isNewline }) {
            guard let entry = Exclusions.normalise(String(piece)) else {
                problems += 1
                continue
            }
            if !value.entries.contains(entry) {
                value.entries.append(entry)
            }
            added += 1
        }
        if added == 0, problems == 0 {
            return "Type a site, an address or a range."
        }
        return problems == 0 ? nil : "Not a site, an address or a range. Examples: example.com, 203.0.113.7, 203.0.113.0/24."
    }
}

/// Excluded: sites and addresses that go around the VPN. Not apps: iOS does not allow that.
struct ExcludedView: View {
    @EnvironmentObject private var exclusions: ExclusionStore
    @EnvironmentObject private var vpn: VPN
    @State private var typed = ""
    @State private var problem: String?
    @FocusState private var typing: Bool

    var body: some View {
        List {
            Section {
                Toggle(isOn: $exclusions.value.localNetwork) {
                    Label("Local Network", systemImage: "wifi")
                }
                Toggle(isOn: $exclusions.value.iranianSites) {
                    Label("Sites Ending in .ir", systemImage: "globe")
                }
            } header: {
                Text("Ready-Made")
            } footer: {
                Text("Local Network keeps printers, your router and AirPlay reachable while the VPN is on.")
            }

            Section {
                HStack {
                    TextField("example.com or 203.0.113.0/24", text: $typed)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                        .submitLabel(.done)
                        .focused($typing)
                        .onSubmit(add)
                    Button("Add", action: add)
                        .disabled(typed.trimmingCharacters(in: .whitespaces).isEmpty)
                }
                ForEach(exclusions.value.entries, id: \.self) { entry in
                    HStack {
                        Text(entry)
                            .font(.body.monospaced())
                            .lineLimit(1)
                            .truncationMode(.middle)
                        Spacer()
                        Text(kindWord(entry))
                            .foregroundStyle(.secondary)
                    }
                }
                .onDelete { offsets in
                    exclusions.value.entries.remove(atOffsets: offsets)
                }
            } header: {
                Text("Your List")
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    if let problem {
                        Text(problem).foregroundStyle(.red)
                    }
                    Text("A site covers everything under it: example.com also excludes www.example.com. Swipe an entry to remove it.")
                }
            }

            Section {
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    Text("What is listed here goes straight out over your own connection, with your own address, instead of through the VPN.")
                    Text("This excludes sites and addresses, not apps. iOS lets only organisations that manage a device leave single apps out of a VPN.")
                    Text(vpn.phase == .off
                        ? "Changes are saved at once."
                        : "Changes are saved at once and apply the next time the VPN connects.")
                }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle("Excluded")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if !exclusions.value.entries.isEmpty {
                EditButton()
            }
        }
    }

    private func add() {
        problem = exclusions.add(typed)
        if problem == nil {
            typed = ""
        }
    }

    private func kindWord(_ entry: String) -> String {
        switch Exclusions.kind(of: entry) {
        case .domain?: return "Site"
        case .address4?, .address6?: return "Address"
        case .range4?, .range6?: return "Range"
        case nil: return ""
        }
    }
}
