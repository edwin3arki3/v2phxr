import SwiftUI

@main
struct V2pherApp: App {
    @StateObject private var store: Store
    @StateObject private var vpn: VPN
    @StateObject private var session: Session
    @StateObject private var account: Account
    @StateObject private var exclusions = ExclusionStore()

    init() {
        let store = Store()
        let vpn = VPN()
        _store = StateObject(wrappedValue: store)
        _vpn = StateObject(wrappedValue: vpn)
        let session = Session(store: store, vpn: vpn)
        _session = StateObject(wrappedValue: session)
        _account = StateObject(wrappedValue: Account(store: store, vpn: vpn, session: session))
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(store)
                .environmentObject(vpn)
                .environmentObject(session)
                .environmentObject(account)
                .environmentObject(exclusions)
        }
    }
}

enum AppTab: Hashable {
    case home, servers, routing, logs
}

/// What comes before everything else: a required update leaves only the update screen, and without an account
/// there is only the sign-in screen. Signed in, the four tabs.
struct RootView: View {
    @EnvironmentObject private var account: Account

    var body: some View {
        Group {
            switch account.state {
            case .updateRequired:
                UpdateRequiredView()
            case .signedOut:
                SignInView()
            case .signedIn:
                MainTabs()
            }
        }
        .animation(.default, value: account.state)
    }
}

/// The four tabs.
struct MainTabs: View {
    @EnvironmentObject private var vpn: VPN
    @EnvironmentObject private var store: Store
    @Environment(\.scenePhase) private var scenePhase
    @State private var tab: AppTab = .home

    /// Subscriptions are asked when their time has come: looked at once a minute while the app is open, and
    /// whenever it comes back to the front. iOS does not run the app in between.
    private let minute = Timer.publish(every: 60, on: .main, in: .common).autoconnect()

    var body: some View {
        TabView(selection: $tab) {
            HomeView(tab: $tab)
                .tabItem { Label("Home", systemImage: "power") }
                .tag(AppTab.home)
            ServersView()
                .tabItem { Label("Servers", systemImage: "server.rack") }
                .tag(AppTab.servers)
            RoutingView()
                .tabItem { Label("Routing", systemImage: "arrow.triangle.branch") }
                .tag(AppTab.routing)
            LogsView()
                .tabItem { Label("Logs", systemImage: "doc.text") }
                .tag(AppTab.logs)
        }
        .task { await store.updateDue(vpnOn: vpn.phase == .on) }
        .onReceive(minute) { _ in
            Task { await store.updateDue(vpnOn: vpn.phase == .on) }
        }
        .onChange(of: scenePhase) { phase in
            if phase == .active {
                Task { await store.updateDue(vpnOn: vpn.phase == .on) }
            }
        }
    }
}
