import SwiftUI
import UIKit

/// Home: the connect button, what it connects through, and the facts about the connection.
struct HomeView: View {
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var vpn: VPN
    @EnvironmentObject private var session: Session
    @EnvironmentObject private var account: Account
    @EnvironmentObject private var routing: RoutingStore
    @Binding var tab: AppTab
    @State private var confirmingSignOut = false

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ConnectButton(phase: vpn.phase, since: vpn.connectedSince, leak: session.leak) {
                        Task { await session.connectOrDisconnect() }
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets())
                }

                if session.leak {
                    Section {
                        Label {
                            VStack(alignment: .leading, spacing: 4) {
                                Text("IP Leak Detected").font(.headline)
                                Text("The VPN is on, but websites still see your own address. Traffic is going around the tunnel.")
                                    .font(.subheadline)
                                    .foregroundStyle(.secondary)
                            }
                        } icon: {
                            Image(systemName: "exclamationmark.triangle.fill")
                                .foregroundStyle(.yellow)
                        }
                        Button("Check Again") {
                            Task { await session.checkAgain() }
                        }
                    }
                }

                if let failure = vpn.failure, vpn.phase == .off {
                    Section {
                        Label {
                            Text(failure)
                        } icon: {
                            Image(systemName: "exclamationmark.circle.fill")
                                .foregroundStyle(.red)
                        }
                    }
                }

                Section("Server") {
                    Button {
                        tab = .servers
                    } label: {
                        HStack(spacing: 12) {
                            FlagMark(flag: store.selected?.flag)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(store.selected?.name ?? "No Server")
                                    .foregroundStyle(.primary)
                                    .lineLimit(1)
                                Text(store.selected?.summary ?? "Add one by link or QR code")
                                    .font(.footnote)
                                    .foregroundStyle(.secondary)
                                    .lineLimit(1)
                                    .truncationMode(.middle)
                            }
                            Spacer(minLength: 8)
                            Image(systemName: "chevron.right")
                                .font(.footnote.weight(.semibold))
                                .foregroundStyle(.tertiary)
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityHint("Opens the list of servers")
                }

                Section {
                    Button {
                        tab = .routing
                    } label: {
                        HStack {
                            Text("Direct Rules")
                            Spacer(minLength: 8)
                            Text("\(routing.value.directCount)")
                                .foregroundStyle(.secondary)
                            Image(systemName: "chevron.right")
                                .font(.footnote.weight(.semibold))
                                .foregroundStyle(.tertiary)
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityHint("Opens Routing")
                } footer: {
                    Text("Routing rules that send sites and addresses around the VPN.")
                }

                Section("Connection") {
                    LabeledContent("Public IP", value: ipText)
                    LabeledContent("Exit Location", value: locationText)
                    LabeledContent("Upload", value: vpn.phase == .on ? Format.bytes(vpn.up) : "—")
                    LabeledContent("Download", value: vpn.phase == .on ? Format.bytes(vpn.down) : "—")
                }
                .monospacedDigit()
            }
            .listStyle(.insetGrouped)
            .navigationTitle("v2pher")
            .toolbar {
                ToolbarItem(placement: .primaryAction) {
                    Menu {
                        Section(account.username.isEmpty ? "Signed in" : "Signed in as \(account.username)") {
                            Button(role: .destructive) {
                                confirmingSignOut = true
                            } label: {
                                Label("Sign Out", systemImage: "rectangle.portrait.and.arrow.right")
                            }
                        }
                    } label: {
                        Label("Account", systemImage: "person.crop.circle")
                    }
                }
            }
            .confirmationDialog(
                "Sign out of v2pher?",
                isPresented: $confirmingSignOut,
                titleVisibility: .visible
            ) {
                Button("Sign Out", role: .destructive) {
                    Task { await account.signOut() }
                }
            } message: {
                Text("The VPN is turned off and the servers of your account are removed from this iPhone.")
            }
            .animation(.default, value: session.leak)
            .animation(.default, value: vpn.failure)
        }
    }

    private var ipText: String {
        if let exit = session.exit { return exit.ip }
        if session.checking { return "Checking…" }
        if session.unanswered { return "No answer" }
        return "—"
    }

    private var locationText: String {
        if let exit = session.exit {
            let flag = Flag.of(countryCode: exit.countryCode).map { $0 + " " } ?? ""
            return flag + (exit.countryName ?? exit.countryCode ?? "Unknown")
        }
        if session.checking { return "Checking…" }
        return "—"
    }
}

/// The one big control: a round power button, with what it is doing written under it.
struct ConnectButton: View {
    let phase: VPN.Phase
    let since: Date?
    let leak: Bool
    let toggle: () -> Void

    @ScaledMetric(relativeTo: .largeTitle) private var size: CGFloat = 148

    private var title: String {
        switch phase {
        case .off: return "Not Connected"
        case .connecting: return "Connecting…"
        case .on: return leak ? "Connected, Exposed" : "Connected"
        case .disconnecting: return "Disconnecting…"
        }
    }

    private var fill: Color {
        switch phase {
        case .on: return leak ? .yellow : .accentColor
        case .connecting: return .accentColor.opacity(0.45)
        case .off, .disconnecting: return Color(.tertiarySystemFill)
        }
    }

    private var symbolColor: Color {
        switch phase {
        case .on, .connecting: return .black.opacity(0.85)
        case .off, .disconnecting: return .secondary
        }
    }

    var body: some View {
        VStack(spacing: 16) {
            Button {
                UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                toggle()
            } label: {
                ZStack {
                    Circle().fill(fill)
                    if phase == .connecting || phase == .disconnecting {
                        ProgressView()
                            .controlSize(.large)
                            .tint(symbolColor)
                    } else {
                        Image(systemName: "power")
                            .font(.system(size: size * 0.36, weight: .semibold))
                            .foregroundStyle(symbolColor)
                    }
                }
                .frame(width: size, height: size)
                .shadow(color: phase == .on && !leak ? Color.accentColor.opacity(0.35) : .clear, radius: 18)
                .contentShape(Circle())
            }
            .buttonStyle(PressScale())
            .disabled(phase == .disconnecting)
            .accessibilityLabel("VPN")
            .accessibilityValue(title)
            .accessibilityHint(phase == .off ? "Connects" : "Disconnects")

            VStack(spacing: 4) {
                Text(title)
                    .font(.title2.weight(.semibold))
                if phase == .on, let since {
                    TimelineView(.periodic(from: .now, by: 1)) { context in
                        Text(Format.duration(Int(context.date.timeIntervalSince(since))))
                            .font(.body.monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                } else {
                    Text(phase == .off ? "Tap to connect" : " ")
                        .font(.body)
                        .foregroundStyle(.secondary)
                }
            }
            .accessibilityElement(children: .combine)
        }
        .animation(.easeInOut(duration: 0.25), value: phase)
    }
}

private struct PressScale: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.95 : 1)
            .animation(.easeOut(duration: 0.15), value: configuration.isPressed)
    }
}
