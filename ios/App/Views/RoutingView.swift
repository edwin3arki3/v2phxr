import SwiftUI

/// Routing: where each kind of traffic goes. In this build the rules are fixed; choosing rule sets comes later.
struct RoutingView: View {
    private struct Rule: Identifiable {
        let id = UUID()
        let what: String
        let detail: String
        let goes: String
        let symbol: String
        let color: Color
    }

    private let rules = [
        Rule(what: "Everything Else", detail: "All apps, IPv4 and IPv6", goes: "Server", symbol: "lock.shield", color: .accentColor),
        Rule(what: "Name Lookups", detail: "DNS is answered through the server, not by your network", goes: "Server", symbol: "magnifyingglass", color: .accentColor),
        Rule(what: "QUIC", detail: "UDP on port 443 is refused, so apps use TCP, which travels better", goes: "Blocked", symbol: "nosign", color: .red),
    ]

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(rules) { rule in
                        HStack(spacing: 12) {
                            Image(systemName: rule.symbol)
                                .font(.title3)
                                .foregroundStyle(rule.color)
                                .frame(width: 30)
                                .accessibilityHidden(true)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(rule.what)
                                Text(rule.detail)
                                    .font(.footnote)
                                    .foregroundStyle(.secondary)
                            }
                            Spacer(minLength: 8)
                            Text(rule.goes)
                                .foregroundStyle(.secondary)
                        }
                        .accessibilityElement(children: .combine)
                    }
                } header: {
                    Text("Rules")
                } footer: {
                    Text("These rules are fixed in this version. Choosing rule sets comes in a later one.")
                }

                Section {
                    NavigationLink {
                        ExcludedView()
                    } label: {
                        Label("Excluded", systemImage: "arrow.uturn.right")
                    }
                } footer: {
                    Text("Sites and addresses that go around the VPN, your local network among them. Apps cannot be excluded on iPhone: iOS allows that only on devices managed by an organisation.")
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle("Routing")
        }
    }
}
