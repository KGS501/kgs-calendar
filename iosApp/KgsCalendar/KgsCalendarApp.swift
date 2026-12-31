import SwiftUI
import KgsSharedUi

@main
struct KgsCalendarApp: App {
    private static let maxIcsBytes = 2 * 1024 * 1024

    init() {
        MainViewControllerKt.onAppLaunch()
    }

    var body: some Scene {
        WindowGroup {
            CalendarRoot()
                .ignoresSafeArea()
                // Calendar files opened with the app (Files, Mail, the share sheet), as Android's IcsImportActivity.
                .onOpenURL { url in
                    // Text shared with the KgsShare extension, as Android's share target.
                    if url.scheme == "kgscalendar" {
                        guard url.host == "share" else { return }
                        let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
                        MainViewControllerKt.openSharedText(
                            subject: items.first { $0.name == "subject" }?.value,
                            text: items.first { $0.name == "text" }?.value
                        )
                        return
                    }
                    guard url.isFileURL else { return }
                    let scoped = url.startAccessingSecurityScopedResource()
                    defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                    let removeInboxIfNeeded = {
                        if url.deletingLastPathComponent().lastPathComponent == "Inbox" {
                            try? FileManager.default.removeItem(at: url)
                        }
                    }
                    let resourceValues = try? url.resourceValues(forKeys: [.isRegularFileKey, .isDirectoryKey])
                    if resourceValues?.isDirectory == true || resourceValues?.isRegularFile == false {
                        removeInboxIfNeeded()
                        return
                    }
                    // Read into a private copy in bounded chunks: avoids copying directories/symlinks,
                    // eliminates TOCTOU size checks, and works when File Providers omit .fileSizeKey.
                    let safeName = url.lastPathComponent.isEmpty ? "calendar.ics" : url.lastPathComponent
                    let copy = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + "-" + safeName)
                    guard Self.copyBoundedFile(from: url, to: copy, maxBytes: Self.maxIcsBytes) else {
                        try? FileManager.default.removeItem(at: copy)
                        removeInboxIfNeeded()
                        return
                    }
                    // Files handed over by other apps land in Documents/Inbox; the private copy replaces them.
                    removeInboxIfNeeded()
                    MainViewControllerKt.openFile(path: copy.path)
                }
        }
    }

    private static func copyBoundedFile(from source: URL, to destination: URL, maxBytes: Int) -> Bool {
        guard let reader = try? FileHandle(forReadingFrom: source) else { return false }
        defer { try? reader.close() }
        guard FileManager.default.createFile(atPath: destination.path, contents: nil, attributes: nil),
              let writer = try? FileHandle(forWritingTo: destination) else {
            return false
        }
        defer { try? writer.close() }
        var total = 0
        let chunkSize = 64 * 1024
        while true {
            let remaining = maxBytes - total
            let toRead = min(chunkSize, remaining + 1)
            guard let chunk = try? reader.read(upToCount: toRead), !chunk.isEmpty else {
                break
            }
            total += chunk.count
            if total > maxBytes {
                return false
            }
            do {
                try writer.write(contentsOf: chunk)
            } catch {
                return false
            }
        }
        return total > 0
    }
}

private struct CalendarRoot: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
