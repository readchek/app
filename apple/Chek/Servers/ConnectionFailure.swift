import Foundation

extension DisplayError {
    /// What to say when no library answered at `address`. Each cause has its
    /// own fix, so "check the address" alone would leave people guessing.
    init(connectingTo address: URL, _ error: ChekError) {
        let host = address.host() ?? address.absoluteString
        let isLocal = isLocalNetwork(host)
        switch error {
        case .invalidResponse, .notFound, .unauthorized, .progressConflict:
            self.init(
                title: String(localized: "Not a Chek Library"),
                message: String(localized: "Something answered at this address, but it isn't a Chek library. Check the address and its port.")
            )
        case .server(let status, _):
            self.init(
                title: String(localized: "The Library Isn't Answering"),
                message: String(localized: "Its server had a problem (error \(status)). Try again in a few minutes."),
                kind: .connection
            )
        case .offline(let reason):
            switch reason.code {
            case .appTransportSecurityRequiresSecureConnection:
                self.init(
                    title: String(localized: "This Address Isn't Secure"),
                    message: String(localized: "Chek only uses http:// for libraries on your own network. Use the library's https:// address.")
                )
            case .secureConnectionFailed, .serverCertificateUntrusted, .serverCertificateHasBadDate,
                 .serverCertificateHasUnknownRoot, .serverCertificateNotYetValid:
                self.init(
                    title: String(localized: "Couldn't Connect Securely"),
                    message: isLocal
                        ? String(localized: "If the library's address starts with http://, type that too. Otherwise its certificate isn't one this device trusts.")
                        : String(localized: "This device doesn't trust the certificate at this address. Check the address, or ask whoever runs the library.")
                )
            case .cannotFindHost, .dnsLookupFailed:
                self.init(
                    title: String(localized: "Couldn't Find This Address"),
                    message: isLocal
                        ? String(localized: "Check the spelling, and that this device is on the same network as the library.")
                        : String(localized: "Check the spelling and your internet connection."),
                    kind: .connection
                )
            case .notConnectedToInternet where isLocal:
                // What iOS answers both without Wi-Fi and when Local Network
                // is off for Chek, so it says both.
                self.init(
                    title: String(localized: "Chek Can't Reach Your Network"),
                    message: String(localized: "This library is on your own network. Check that Wi-Fi is on, and that Local Network is on for Chek in Settings."),
                    kind: .localNetwork
                )
            case .cannotConnectToHost where isLocal, .timedOut where isLocal, .networkConnectionLost where isLocal:
                self.init(
                    title: String(localized: "The Library Didn't Answer"),
                    message: address.port.map { port in
                        String(localized: "Check that this device is on the same network, that the library is running, and that \(String(port)) is its port.")
                    } ?? String(localized: "Check that this device is on the same network. The address may need a port too, such as \(host):8080."),
                    kind: .connection
                )
            default:
                self.init(
                    title: String(localized: "Couldn't Connect"),
                    message: String(localized: "Check the address and your internet connection."),
                    kind: .connection
                )
            }
        }
    }
}
