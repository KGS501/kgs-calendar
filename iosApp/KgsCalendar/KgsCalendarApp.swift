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
        let controller = MainViewControllerKt.MainViewController()
        if #available(iOS 26.0, *), UIDevice.current.userInterfaceIdiom == .pad {
            controller.view.addSubview(WindowControlsSpace())
        }
        return controller
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

/// An invisible view as high as the part of the window's top that iPadOS covers: the status bar, or the buttons of a
/// window that doesn't fill the screen. It is laid out again whenever that changes, and tells the app.
@available(iOS 26.0, *)
private final class WindowControlsSpace: UIView {
    override func didMoveToWindow() {
        super.didMoveToWindow()
        guard let window else { return }
        isHidden = true
        translatesAutoresizingMaskIntoConstraints = false
        NSLayoutConstraint.activate([
            leadingAnchor.constraint(equalTo: window.leadingAnchor),
            widthAnchor.constraint(equalTo: window.widthAnchor),
            topAnchor.constraint(equalTo: window.topAnchor),
            bottomAnchor.constraint(equalTo: window.layoutGuide(for: .safeArea(cornerAdaptation: .vertical)).topAnchor),
        ])
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard let window, let scene = window.windowScene else { return }
        // Back in full screen, iPadOS keeps reporting the smaller window's safe area until the iPad is turned.
        let fillsScreen = window.bounds.size == scene.screen.bounds.size
        let statusBar = fillsScreen ? scene.statusBarManager?.statusBarFrame.height : nil
        AppInsets_iosKt.updateWindowControlsBottom(points: statusBar ?? bounds.height)
    }
}
