import Foundation
import Network
import SwiftData
import SwiftUI
import Testing
import UIKit
@testable import Chek

/// Temporary: draws the first-run screens into CI's log. Removed before review.
@MainActor
@Suite(.serialized)
struct FirstRunShots {
    final class Stub: @unchecked Sendable {
        let listener: NWListener
        nonisolated(unsafe) var setupRequired = true
        init() throws { listener = try NWListener(using: .tcp, on: .any) }
        func start() async -> UInt16 {
            listener.newConnectionHandler = { [self] connection in
                connection.start(queue: .global())
                connection.receive(minimumIncompleteLength: 1, maximumLength: 65536) { data, _, _, _ in
                    let line = String(decoding: data ?? Data(), as: UTF8.self).split(separator: "\r\n").first.map(String.init) ?? ""
                    let path = line.split(separator: " ").dropFirst().first.map(String.init) ?? "/"
                    var status = "200 OK", body = #"{"items":[]}"#
                    if path == "/health" { body = #"{"status":"ok"}"# }
                    else if path == "/api/v1/server" { body = #"{"version":"0.6.0","setupRequired":\#(self.setupRequired)}"# }
                    else if path == "/moved/health" { body = #"{"status":"ok"}"# }
                    else if path == "/moved/api/v1/auth/sign-in" { status = "307 Temporary Redirect\r\nLocation: /api/v1/auth/sign-in" }
                    else if path.hasSuffix("/health") { body = "<html>" }
                    else if path.hasSuffix("sign-in") {
                        if self.setupRequired { status = "401 Unauthorized"; body = #"{"code":"unauthorized","message":"no"}"# }
                        else { body = #"{"token":"t","user":{"id":1,"name":"arya","role":"admin"}}"# }
                    } else if path == "/api/v1/me" { body = #"{"id":1,"name":"arya","role":"admin"}"# }
                    let answer = "HTTP/1.1 \(status)\r\nContent-Type: application/json\r\nContent-Length: \(body.utf8.count)\r\nConnection: close\r\n\r\n\(body)"
                    connection.send(content: Data(answer.utf8), completion: .contentProcessed { _ in connection.cancel() })
                }
            }
            listener.start(queue: .global())
            while listener.port == nil || listener.port == .any { try? await Task.sleep(for: .milliseconds(20)) }
            return listener.port!.rawValue
        }
    }

    func say(_ text: String) { print("FIRSTRUN \(text)") }

    func shot(_ name: String, _ window: UIWindow, after seconds: Double = 1.5) async {
        try? await Task.sleep(for: .seconds(seconds))
        let format = UIGraphicsImageRendererFormat()
        format.scale = 2
        let image = UIGraphicsImageRenderer(bounds: window.bounds, format: format).image { _ in
            window.drawHierarchy(in: window.bounds, afterScreenUpdates: true)
        }
        let data = image.jpegData(compressionQuality: 0.6)!.base64EncodedString()
        var index = 0, rest = data[...]
        while !rest.isEmpty {
            print("SHOT|\(name)|\(index)|\(rest.prefix(4000))|")
            rest = rest.dropFirst(4000)
            index += 1
        }
    }

    @Test func draw() async throws {
        UserDefaults.standard.set("finished", forKey: "library.filter")
        let app = AppDependencies(container: try .chek(inMemory: true), defaults: UserDefaults(suiteName: "shots")!)
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(rootView: RootView().appEnvironment(app).modelContainer(app.container))
        window.makeKeyAndVisible()
        await shot("01-home", window)
        app.router.tab = .browse
        await shot("02-shared", window)

        // Import with the Finished filter on: one good file, several bad.
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var files = [folder.appending(path: "The Long Field.txt")]
        try Data("It was a long field.\n".utf8).write(to: files[0])
        for name in ["Old Scan 1.cbr", "Old Scan 2.cbr", "Old Scan 10.cbr"] {
            let url = folder.appending(path: name)
            try (Data("Rar!".utf8) + Data([0x1A, 7, 0]) + Data(count: 400)).write(to: url)
            files.append(url)
        }
        let broken = folder.appending(path: "Broken.epub")
        try Data("PK\u{3}\u{4} nope".utf8).write(to: broken)
        files.append(broken)
        app.router.tab = .library
        app.library.importBooks(from: files)
        await shot("03-import-failures", window, after: 3)
        say(app.library.failureSummary.replacing("\n", with: " / "))
        app.library.failures = []
        await shot("04-library-after-import", window)
        say("filter \(UserDefaults.standard.string(forKey: "library.filter") ?? "nil")")
        app.library.markFinished(try app.container.mainContext.fetch(FetchDescriptor<Book>()))
        app.router.tab = .home
        await shot("05-home-all-finished", window)

        // A server nobody set up, then the same one empty, run by you.
        let stub = try Stub()
        let port = await stub.start()
        for address in ["localhost:\(port)/moved", "localhost:\(port)/read/12", "localhost:\(port)/admin", "localhost:9", "https://localhost:\(port)", "http://example.com", "example.com", "nas:8080", "192.0.2.1:8080", "nothing.invalid", ""] {
            do {
                let account = try await app.servers.connect(address: address, name: "arya", password: "x")
                say("\(address) connected \(account.baseURL)")
            } catch { say("\(address) -> \(error.title) | \(error.message ?? "") | \(error.kind)") }
        }
        for probe in ["http://100.64.0.1:9/", "http://8.8.8.8:9/", "http://192.168.255.254:9/", "http://nas:9/", "http://nas.lan:9/", "http://[fd12:3456::1]:9/"] {
            do { _ = try await URLSession.shared.data(for: URLRequest(url: URL(string: probe)!, timeoutInterval: 2)) }
            catch { say("probe \(probe) \((error as NSError).code)") }
        }
        stub.setupRequired = false
        let account = try await app.servers.connect(address: "localhost:\(port)/admin", name: "arya", password: "x")
        say("connected \(account.baseURL)")
        app.router.tab = .browse
        app.router.browsePath = [.server(account.id)]
        await shot("06-empty-library-admin", window, after: 2.5)
        await app.servers.remove(account)

        // The form's errors, as they sit under the fields.
        let errors = [
            DisplayError(connectingTo: URL(string: "http://192.168.1.20")!, .offline(URLError(.timedOut))),
            DisplayError(connectingTo: URL(string: "http://192.168.1.20:8080")!, .offline(URLError(.notConnectedToInternet))),
            DisplayError(connectingTo: URL(string: "http://192.168.1.20:8080")!, .invalidResponse),
        ]
        window.rootViewController = UIHostingController(rootView: Form {
            ForEach(errors, id: \.self) { error in
                Section { Text(verbatim: "192.168.1.20") } footer: { FormError(error: error) }
            }
        })
        await shot("07-form-errors", window)
        window.rootViewController = UIHostingController(rootView: OpeningSampleView())
        await shot("08-opening-sample", window)
        UserDefaults.standard.removeObject(forKey: "library.filter")
        window.isHidden = true
    }
}
