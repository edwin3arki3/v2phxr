import SwiftUI
import UIKit

/// Logs: what the tunnel did, and what the core (Xray) complained about, for the last connection.
struct LogsView: View {
    private enum Source: String, CaseIterable {
        case tunnel = "Tunnel"
        case core = "Core"
    }

    @State private var source: Source = .tunnel
    @State private var text = ""

    private let tick = Timer.publish(every: 2, on: .main, in: .common).autoconnect()

    var body: some View {
        NavigationStack {
            Group {
                if text.isEmpty {
                    VStack(spacing: 8) {
                        Image(systemName: "doc.text")
                            .font(.largeTitle)
                            .foregroundStyle(.secondary)
                        Text("No Log Yet")
                            .font(.title3.weight(.semibold))
                        Text("Lines appear here once the VPN has been turned on.")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.center)
                    }
                    .padding(32)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    ScrollView {
                        Text(text)
                            .font(.system(.footnote, design: .monospaced))
                            .textSelection(.enabled)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding()
                    }
                }
            }
            .safeAreaInset(edge: .top) {
                Picker("Source", selection: $source) {
                    ForEach(Source.allCases, id: \.self) { item in
                        Text(item.rawValue).tag(item)
                    }
                }
                .pickerStyle(.segmented)
                .padding(.horizontal)
                .padding(.vertical, 8)
                .background(.bar)
            }
            .navigationTitle("Logs")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        UIPasteboard.general.string = text
                    } label: {
                        Label("Copy", systemImage: "doc.on.doc")
                    }
                    .disabled(text.isEmpty)
                }
            }
            .onAppear(perform: load)
            .onChange(of: source) { _ in load() }
            .onReceive(tick) { _ in load() }
        }
    }

    private func load() {
        let url = source == .tunnel ? Shared.tunnelLogURL : Shared.coreLogURL
        guard let data = try? Data(contentsOf: url) else {
            text = ""
            return
        }
        // The end of the file is what matters; a long session's log is not shown whole
        let tail = data.suffix(24_000)
        let loaded = String(decoding: tail, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
        if loaded != text {
            text = loaded
        }
    }
}
