import SwiftUI

/// The routing rules as the app holds them: every change is saved at once.
@MainActor
final class RoutingStore: ObservableObject {
    @Published var value: RoutingSettings {
        didSet {
            if value != oldValue {
                value.save()
            }
        }
    }

    init() {
        value = RoutingSettings.load()
    }

    /// A new, empty rule of the user's own at the end of the list. Returns its id.
    func addRule() -> String {
        let rule = RoutingRule(id: UUID().uuidString, name: "New Rule", action: .direct, enabled: true, entries: [])
        value.rules.append(rule)
        return rule.id
    }

    func remove(id: String) {
        value.rules.removeAll { $0.id == id && !$0.builtIn }
    }

    /// Adds what was typed to a rule. Returns what is wrong with it, or nil.
    func add(_ raw: String, to id: String) -> String? {
        guard let index = value.rules.firstIndex(where: { $0.id == id }) else { return nil }
        var rule = value.rules[index]
        var problems = 0
        var added = 0
        for piece in raw.split(whereSeparator: { $0 == "," || $0 == " " || $0.isNewline }) {
            guard let entry = Entry.normalise(String(piece)) else {
                problems += 1
                continue
            }
            if !rule.entries.contains(entry) {
                rule.entries.append(entry)
            }
            added += 1
        }
        value.rules[index] = rule
        if added == 0, problems == 0 {
            return "Type a site, an address or a range."
        }
        return problems == 0 ? nil : "Not a site, an address or a range. Examples: example.com, 203.0.113.7, 203.0.113.0/24."
    }
}

extension RoutingRule.Action {
    var symbol: String {
        switch self {
        case .direct: return "arrow.uturn.right"
        case .block: return "nosign"
        case .proxy: return "lock.shield"
        }
    }

    var color: Color {
        switch self {
        case .direct: return .orange
        case .block: return .red
        case .proxy: return .accentColor
        }
    }

    var explanation: String {
        switch self {
        case .direct: return "Goes straight out over your own connection, with your own address, around the VPN."
        case .block: return "Is refused: nothing listed here can be reached while the VPN is on."
        case .proxy: return "Goes through the server, even where a rule further down the list says otherwise."
        }
    }
}

/// Routing: the rules that decide where each connection goes, tried from the top.
struct RoutingView: View {
    @EnvironmentObject private var routing: RoutingStore
    @EnvironmentObject private var vpn: VPN
    @State private var path: [String] = []

    var body: some View {
        NavigationStack(path: $path) {
            List {
                Section {
                    ForEach($routing.value.rules) { $rule in
                        NavigationLink(value: rule.id) {
                            RuleRow(rule: $rule)
                        }
                        .deleteDisabled(rule.builtIn)
                    }
                    .onMove { from, to in
                        routing.value.rules.move(fromOffsets: from, toOffset: to)
                    }
                    .onDelete { offsets in
                        let ids = offsets.map { routing.value.rules[$0].id }
                        for id in ids {
                            routing.remove(id: id)
                        }
                    }
                } header: {
                    Text("Rules")
                } footer: {
                    Text("Rules are tried from the top, and the first one that matches decides. Tap Edit to change their order. Rules with a lock come with v2pher: they can be switched and moved, not changed.")
                }

                Section {
                    LabeledContent {
                        Text("Server")
                    } label: {
                        Label("Everything Else", systemImage: "lock.shield")
                    }
                    Toggle(isOn: $routing.value.ipv6) {
                        Label("IPv6", systemImage: "network")
                    }
                } footer: {
                    Text("What no rule matches goes through the server you chose on Home. With IPv6 off, IPv6 connections are refused inside the VPN and apps use IPv4; it never goes around the VPN.")
                }

                Section {
                    FixedRule(
                        name: "Name Lookups",
                        detail: "DNS is answered through the server, not by your network",
                        goes: "Server",
                        symbol: "magnifyingglass",
                        color: .accentColor
                    )
                    FixedRule(
                        name: "QUIC",
                        detail: "UDP on port 443 is refused, so apps use TCP, which travels better",
                        goes: "Block",
                        symbol: "nosign",
                        color: .red
                    )
                } header: {
                    Text("Always")
                }

                Section {
                } footer: {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("Direct rules are how sites and addresses are left out of the VPN on iPhone. Apps cannot be left out: iOS allows that only on devices managed by an organisation.")
                        Text(vpn.phase == .off
                            ? "Changes are saved at once."
                            : "Changes are saved at once and apply the next time the VPN connects.")
                    }
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle("Routing")
            .navigationDestination(for: String.self) { id in
                RuleView(id: id)
            }
            .toolbar {
                ToolbarItem(placement: .navigationBarLeading) {
                    EditButton()
                }
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button {
                        path.append(routing.addRule())
                    } label: {
                        Label("Add Rule", systemImage: "plus")
                    }
                }
            }
        }
    }
}

/// One rule in the list: where it sends things, its name, what it matches, and its switch.
private struct RuleRow: View {
    @Binding var rule: RoutingRule

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: rule.action.symbol)
                .font(.title3)
                .foregroundStyle(rule.enabled ? rule.action.color : Color.secondary)
                .frame(width: 30)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Text(rule.name.isEmpty ? "Unnamed Rule" : rule.name)
                    if rule.builtIn {
                        Image(systemName: "lock.fill")
                            .font(.caption2)
                            .foregroundStyle(.tertiary)
                            .accessibilityLabel("Comes with v2pher")
                    }
                }
                Text("\(rule.action.word) · \(rule.summary)")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
            Spacer(minLength: 8)
            Toggle(rule.name, isOn: $rule.enabled)
                .labelsHidden()
        }
    }
}

private struct FixedRule: View {
    let name: String
    let detail: String
    let goes: String
    let symbol: String
    let color: Color

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: symbol)
                .font(.title3)
                .foregroundStyle(color)
                .frame(width: 30)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(name)
                Text(detail)
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
            Spacer(minLength: 8)
            Text(goes)
                .foregroundStyle(.secondary)
        }
        .accessibilityElement(children: .combine)
    }
}

/// One rule, opened: a ready-made one to read, or one of the user's own to edit.
struct RuleView: View {
    let id: String
    @EnvironmentObject private var routing: RoutingStore
    @Environment(\.dismiss) private var dismiss
    @State private var typed = ""
    @State private var problem: String?
    @State private var confirmingDelete = false
    @FocusState private var typing: Bool

    /// The rule by its id, so that the page survives the list being reordered, and the rule being deleted.
    private var rule: Binding<RoutingRule> {
        Binding(
            get: {
                routing.value.rules.first { $0.id == id }
                    ?? RoutingRule(id: id, name: "", action: .direct, enabled: false, entries: [])
            },
            set: { changed in
                if let index = routing.value.rules.firstIndex(where: { $0.id == id }) {
                    routing.value.rules[index] = changed
                }
            }
        )
    }

    var body: some View {
        let current = rule.wrappedValue
        List {
            Section {
                if current.builtIn {
                    LabeledContent("Name", value: current.name)
                    LabeledContent("Action", value: current.action.word)
                } else {
                    TextField("Name", text: rule.name)
                    Picker("Action", selection: rule.action) {
                        ForEach(RoutingRule.Action.allCases, id: \.self) { action in
                            Text(action.word).tag(action)
                        }
                    }
                }
                Toggle("On", isOn: rule.enabled)
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    Text(current.action.explanation)
                    if let note = current.note {
                        Text(note)
                    }
                }
            }

            Section {
                if !current.builtIn {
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
                }
                ForEach(current.entries, id: \.self) { entry in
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
                    rule.wrappedValue.entries.remove(atOffsets: offsets)
                }
                .deleteDisabled(current.builtIn)
            } header: {
                Text("Matches")
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    if let problem {
                        Text(problem).foregroundStyle(.red)
                    }
                    if current.builtIn {
                        Text("A site covers everything under it.")
                    } else {
                        Text("A site covers everything under it: example.com also matches www.example.com. Swipe an entry to remove it.")
                    }
                }
            }

            if !current.builtIn {
                Section {
                    Button("Delete Rule", role: .destructive) {
                        confirmingDelete = true
                    }
                }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(current.name.isEmpty ? "Rule" : current.name)
        .navigationBarTitleDisplayMode(.inline)
        .confirmationDialog("Delete this rule?", isPresented: $confirmingDelete, titleVisibility: .visible) {
            Button("Delete Rule", role: .destructive) {
                dismiss()
                routing.remove(id: id)
            }
        }
    }

    private func add() {
        problem = routing.add(typed, to: id)
        if problem == nil {
            typed = ""
        }
    }

    private func kindWord(_ entry: String) -> String {
        switch Entry.kind(of: entry) {
        case .domain?: return "Site"
        case .address4?, .address6?: return "Address"
        case .range4?, .range6?: return "Range"
        case nil: return ""
        }
    }
}
