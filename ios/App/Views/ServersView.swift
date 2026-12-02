import SwiftUI
import UIKit

/// Servers, in groups: the app's own feed first, then the subscriptions that were added, then the servers added
/// by hand. Tapping one chooses it.
struct ServersView: View {
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var vpn: VPN
    @EnvironmentObject private var session: Session
    @State private var adding = false

    var body: some View {
        NavigationStack {
            List {
                ForEach(store.subscriptions) { subscription in
                    let servers = store.servers(of: subscription)
                    Section {
                        if servers.isEmpty {
                            Text(emptyNote(subscription))
                                .foregroundStyle(.secondary)
                        } else {
                            ForEach(servers) { server in
                                row(server)
                            }
                        }
                    } header: {
                        SubscriptionHeader(
                            subscription: subscription,
                            updating: store.updating.contains(subscription.id),
                            update: { Task { await store.update(subscription.id, vpnOn: vpn.phase == .on) } },
                            remove: { store.removeSubscription(subscription) }
                        )
                    } footer: {
                        Text(status(subscription))
                    }
                }

                if !store.ownServers.isEmpty {
                    Section("Added by You") {
                        ForEach(store.ownServers) { server in
                            row(server)
                                .swipeActions(edge: .trailing) {
                                    Button("Delete", role: .destructive) {
                                        store.remove(server)
                                    }
                                }
                        }
                    }
                }

                if vpn.phase != .off, !store.servers.isEmpty {
                    Section {
                    } footer: {
                        Text("Delay is measured with the VPN off. While it is on, the measurement would travel through it.")
                    }
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle("Servers")
            .refreshable {
                await store.updateAll(vpnOn: vpn.phase == .on)
            }
            .toolbar {
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        adding = true
                    } label: {
                        Label("Add", systemImage: "plus")
                    }
                }
                ToolbarItem(placement: .navigationBarLeading) {
                    Menu {
                        Button {
                            Task { await store.testAll() }
                        } label: {
                            Label(store.testing ? "Measuring…" : "Measure Delay", systemImage: "speedometer")
                        }
                        .disabled(store.testing || store.servers.isEmpty || vpn.phase != .off)
                        Button {
                            Task { await store.updateAll(vpnOn: vpn.phase == .on) }
                        } label: {
                            Label("Update All", systemImage: "arrow.clockwise")
                        }
                    } label: {
                        Label("More", systemImage: "ellipsis.circle")
                    }
                }
            }
            .sheet(isPresented: $adding) {
                AddServerSheet()
            }
        }
    }

    private func row(_ server: Server) -> some View {
        let chosen = store.selected?.id == server.id
        return Button {
            UISelectionFeedbackGenerator().selectionChanged()
            Task { await session.use(server) }
        } label: {
            HStack(spacing: 12) {
                FlagMark(flag: server.flag)
                VStack(alignment: .leading, spacing: 2) {
                    Text(server.name)
                        .foregroundStyle(.primary)
                        .lineLimit(1)
                    Text(server.summary)
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                        .truncationMode(.middle)
                }
                Spacer(minLength: 8)
                DelayText(delay: server.delay)
                Image(systemName: "checkmark")
                    .font(.body.weight(.semibold))
                    .foregroundStyle(.tint)
                    .opacity(chosen ? 1 : 0)
                    .accessibilityHidden(true)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(chosen ? .isSelected : [])
        .contextMenu {
            Button {
                UIPasteboard.general.string = server.link
            } label: {
                Label("Copy Link", systemImage: "doc.on.doc")
            }
            if server.subID == nil {
                Button(role: .destructive) {
                    store.remove(server)
                } label: {
                    Label("Delete", systemImage: "trash")
                }
            }
        }
    }

    private func emptyNote(_ subscription: Subscription) -> String {
        if store.updating.contains(subscription.id) {
            return "Asking for servers…"
        }
        if subscription.updatedAt == nil {
            return "Not reached yet"
        }
        return "No servers at the moment"
    }

    private func status(_ subscription: Subscription) -> String {
        if store.updating.contains(subscription.id) {
            return "Updating…"
        }
        guard let at = subscription.updatedAt else {
            return subscription.lastError == nil ? "Not updated yet." : "No answer yet. It is asked again automatically."
        }
        if subscription.lastError != nil {
            return "Last answer \(Format.ago(at)). The latest attempt gave nothing."
        }
        return "Updated \(Format.ago(at))."
    }
}

/// A group's header: its name and the actions on it. The built-in feed can only be updated.
private struct SubscriptionHeader: View {
    let subscription: Subscription
    let updating: Bool
    let update: () -> Void
    let remove: () -> Void

    var body: some View {
        HStack {
            Text(subscription.name)
            if subscription.isFeed {
                Image(systemName: "checkmark.seal.fill")
                    .foregroundStyle(.tint)
                    .accessibilityLabel("Built in")
            }
            Spacer()
            if updating {
                ProgressView()
            } else if subscription.isFeed {
                Button("Update", action: update)
                    .font(.footnote)
                    .textCase(nil)
            } else {
                Menu {
                    Button(action: update) {
                        Label("Update Now", systemImage: "arrow.clockwise")
                    }
                    Button {
                        UIPasteboard.general.string = subscription.url
                    } label: {
                        Label("Copy Address", systemImage: "doc.on.doc")
                    }
                    Button(role: .destructive, action: remove) {
                        Label("Remove Subscription", systemImage: "trash")
                    }
                } label: {
                    Image(systemName: "ellipsis.circle")
                        .accessibilityLabel("Subscription actions")
                }
            }
        }
    }
}

private struct DelayText: View {
    let delay: Int?

    var body: some View {
        if let delay {
            Text(delay < 0 ? "No answer" : "\(delay) ms")
                .font(.footnote.monospacedDigit())
                .foregroundStyle(delay < 0 ? Color.red : delay < 300 ? Color.green : delay < 800 ? Color.orange : Color.red)
        }
    }
}

/// Adding: paste server links or a subscription's address, or scan a QR code.
struct AddServerSheet: View {
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var vpn: VPN
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @State private var message: String?
    @State private var scanning = false
    @State private var working = false

    private var isEmpty: Bool {
        text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextEditor(text: $text)
                        .font(.system(.footnote, design: .monospaced))
                        .autocorrectionDisabled()
                        .textInputAutocapitalization(.never)
                        .frame(minHeight: 140)
                        .accessibilityLabel("Links")
                } header: {
                    Text("Links")
                } footer: {
                    Text("Server links (vless://, trojan://) or a subscription address (https://), one per line.")
                }

                Section {
                    Button {
                        if let pasted = UIPasteboard.general.string {
                            text = pasted
                            message = nil
                        }
                    } label: {
                        Label("Paste from Clipboard", systemImage: "doc.on.clipboard")
                    }
                    Button {
                        scanning = true
                    } label: {
                        Label("Scan QR Code", systemImage: "qrcode.viewfinder")
                    }
                }

                if let message {
                    Section {
                        Label {
                            Text(message)
                        } icon: {
                            Image(systemName: "exclamationmark.triangle.fill")
                                .foregroundStyle(.yellow)
                        }
                    }
                }
            }
            .navigationTitle("Add")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    if working {
                        ProgressView()
                    } else {
                        Button("Add") {
                            Task { await add(text) }
                        }
                        .disabled(isEmpty)
                    }
                }
            }
            .fullScreenCover(isPresented: $scanning) {
                ScannerScreen { found in
                    scanning = false
                    Task { await add(found) }
                }
            }
        }
    }

    /// Server links are added as they are. A web address is a subscription: it is added and asked at once.
    private func add(_ input: String) async {
        message = nil
        let result = store.add(text: input)

        let addresses = input.components(separatedBy: .newlines)
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .filter { Store.isWebAddress($0) }
        var answered = 0
        var silent = 0
        if !addresses.isEmpty {
            working = true
            for address in addresses {
                if let subscription = await store.addSubscription(address: address, vpnOn: vpn.phase == .on) {
                    if subscription.lastError == nil {
                        answered += 1
                    } else {
                        silent += 1
                    }
                }
            }
            working = false
        }

        if result.added > 0 || answered > 0 {
            dismiss()
        } else if silent > 0 {
            message = "The subscription was added, but it gave no servers just now. It is asked again automatically."
        } else if result.refused > 0 {
            message = "That link was not understood. vless:// and trojan:// links work; the old vmess:// form with one long code after it does not."
        } else if input.contains("://") {
            message = "That is already in the list."
        } else {
            message = "No server link or subscription address was found."
        }
    }
}
