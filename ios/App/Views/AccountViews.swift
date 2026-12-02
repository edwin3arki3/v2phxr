import SwiftUI
import UIKit

/// The first screen without an account: sign in, or ask the operator for access.
struct SignInView: View {
    @EnvironmentObject private var account: Account
    @State private var username = ""
    @State private var password = ""
    @State private var problem: String?
    @FocusState private var focus: Field?

    private enum Field {
        case username, password
    }

    private var ready: Bool {
        !username.trimmingCharacters(in: .whitespaces).isEmpty && !password.isEmpty && !account.busy
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    VStack(spacing: 8) {
                        Image(systemName: "lock.shield.fill")
                            .font(.system(size: 52))
                            .foregroundStyle(.tint)
                            .accessibilityHidden(true)
                        Text("Sign in to v2pher")
                            .font(.title2.weight(.bold))
                        Text("v2pher works with an account created or approved by its operator.")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .listRowBackground(Color.clear)
                }

                if !account.message.isEmpty {
                    Section {
                        Label(account.message, systemImage: "info.circle.fill")
                    }
                }

                Section {
                    TextField("Username", text: $username)
                        .textContentType(.username)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .focused($focus, equals: .username)
                        .submitLabel(.next)
                        .onSubmit { focus = .password }
                    SecureField("Password", text: $password)
                        .textContentType(.password)
                        .focused($focus, equals: .password)
                        .submitLabel(.go)
                        .onSubmit { signIn() }
                } footer: {
                    if let problem {
                        Text(problem).foregroundStyle(.red)
                    }
                }

                Section {
                    Button(action: signIn) {
                        HStack {
                            Spacer()
                            if account.busy {
                                ProgressView()
                            } else {
                                Text("Sign In").fontWeight(.semibold)
                            }
                            Spacer()
                        }
                    }
                    .disabled(!ready)
                } footer: {
                    Text("While you are signed in, your usage is reported to the operator: how long you were connected, how much traffic you used, and which servers you used.")
                }

                if account.signupOpen {
                    Section {
                        NavigationLink("Request Access") {
                            RequestAccessView()
                        }
                    } footer: {
                        Text("No account yet? Send a request, and sign in once the operator has approved it.")
                    }
                }
            }
            .navigationTitle("v2pher")
            .navigationBarTitleDisplayMode(.inline)
        }
    }

    private func signIn() {
        guard ready else { return }
        focus = nil
        problem = nil
        Task {
            problem = await account.signIn(username: username, password: password)
            if problem == nil {
                password = ""
            }
        }
    }
}

/// Asking for an account: a username and a password, which the operator then approves or not.
struct RequestAccessView: View {
    @EnvironmentObject private var account: Account
    @Environment(\.dismiss) private var dismiss
    @State private var username = ""
    @State private var password = ""
    @State private var problem: String?
    @State private var sent: String?

    private var nameOK: Bool {
        let name = username.trimmingCharacters(in: .whitespaces)
        let allowed = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789._-")
        return (3...32).contains(name.count) && name.unicodeScalars.allSatisfy { allowed.contains($0) }
    }

    private var ready: Bool {
        nameOK && password.count >= 8 && !account.busy
    }

    var body: some View {
        Form {
            if let sent {
                Section {
                    Label(sent, systemImage: "checkmark.circle.fill")
                    Button("Back to Sign In") { dismiss() }
                }
            } else {
                Section {
                    TextField("Username", text: $username)
                        .textContentType(.username)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    SecureField("Password", text: $password)
                        .textContentType(.newPassword)
                } footer: {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Username: 3 to 32 letters, digits, dots, underscores or hyphens. Password: at least 8 characters.")
                        if let problem {
                            Text(problem).foregroundStyle(.red)
                        }
                    }
                }

                Section {
                    Button {
                        problem = nil
                        Task {
                            let result = await account.requestAccess(username: username, password: password)
                            if result.ok {
                                sent = result.message
                            } else {
                                problem = result.message
                            }
                        }
                    } label: {
                        HStack {
                            Spacer()
                            if account.busy {
                                ProgressView()
                            } else {
                                Text("Send Request").fontWeight(.semibold)
                            }
                            Spacer()
                        }
                    }
                    .disabled(!ready)
                } footer: {
                    Text("The operator sees your username and decides. You will not be told here when that happens; try signing in later.")
                }
            }
        }
        .navigationTitle("Request Access")
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// This version is too old for the service: nothing else is available until the app is updated.
struct UpdateRequiredView: View {
    @EnvironmentObject private var account: Account
    @Environment(\.openURL) private var openURL
    @State private var checking = false

    var body: some View {
        VStack(spacing: 14) {
            Spacer()
            Image(systemName: "arrow.down.circle.fill")
                .font(.system(size: 64))
                .foregroundStyle(.tint)
                .accessibilityHidden(true)
            Text("Update Required")
                .font(.title.weight(.bold))
            Text("This version of v2pher (\(Service.appVersion)) is no longer supported. Version \(account.requiredVersion) or later is needed.")
                .font(.body)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
            if account.downloadURL == nil {
                Text("Ask the operator for the link to the new version.")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
            }
            Spacer()
            VStack(spacing: 10) {
                if let url = account.downloadURL {
                    Button {
                        openURL(url)
                    } label: {
                        Text("Get the Update").frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.large)
                }
                Button {
                    checking = true
                    Task {
                        await account.check()
                        checking = false
                    }
                } label: {
                    Group {
                        if checking {
                            ProgressView()
                        } else {
                            Text("Check Again")
                        }
                    }
                    .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
                .controlSize(.large)
                .disabled(checking)
            }
        }
        .padding(24)
    }
}
