import SwiftUI
import KgsSharedUi

@main
struct KgsCalendarApp: App {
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
                    // Read from a private copy: the original may only be readable during this call.
                    let copy = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + "-" + url.lastPathComponent)
                    guard (try? FileManager.default.copyItem(at: url, to: copy)) != nil else { return }
                    // Files handed over by other apps land in Documents/Inbox; the private copy replaces them.
                    if url.deletingLastPathComponent().lastPathComponent == "Inbox" { try? FileManager.default.removeItem(at: url) }
                    MainViewControllerKt.openFile(path: copy.path)
                }
        }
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
