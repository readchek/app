import ChekReader
import SwiftUI

extension View {
    /// Everything the reader does in response to reading rather than to
    /// buttons: saving your place, applying settings and showing the
    /// controls on a middle tap.
    ///
    /// Each one is its own modifier so the values it watches, such as the
    /// location, redraw only it.
    func readerEffects(session: ReaderSession) -> some View {
        self
            .modifier(PositionRecorder(session: session))
            .modifier(ControlsKeeper(session: session))
            .modifier(ReaderKeys(session: session))
            .modifier(MiddleTapHandler(controller: session.controller, session: session))
            .modifier(PreferencesApplier(session: session))
            .modifier(NextChapterWarmer(session: session))
    }
}

/// Saves your place on every page turn and hides the controls once you
/// start reading.
private struct PositionRecorder: ViewModifier {
    let session: ReaderSession
    @Environment(ProgressStore.self) private var progress

    func body(content: Content) -> some View {
        content
            .onChange(of: session.controller.location) { old, location in
                guard let location, session.controller.state == .ready else { return }
                progress.record(location, in: session.item.ref, isAtEnd: session.isOnLastPage)
                // The reader refines the opening location as it lays the
                // page out, which isn't a page turn.
                if let old, !location.isSamePlace(as: old) {
                    session.hideControls()
                    session.leaveEdge()
                }
            }
            .onChange(of: session.controller.state) { _, state in
                if state == .ready {
                    progress.didOpen(session.item.ref)
                }
            }
    }
}

/// Asks for the next chapter's pages once the last page is showing, so
/// the server has them by the time the chapter's end is turned.
private struct NextChapterWarmer: ViewModifier {
    let session: ReaderSession
    @Environment(ServerSync.self) private var sync

    func body(content: Content) -> some View {
        content.task(id: chapter) {
            if let chapter {
                await sync.warm(chapter)
            }
        }
    }

    private var chapter: SourceChapterRef? {
        guard session.isOnLastPage, case .chapter(let chapter)? = session.next.target else { return nil }
        return chapter
    }
}

/// Keeps the controls up while VoiceOver or Switch Control is on.
private struct ControlsKeeper: ViewModifier {
    let session: ReaderSession
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver
    @Environment(\.accessibilitySwitchControlEnabled) private var switchControl

    func body(content: Content) -> some View {
        // On the session too, which is a new one for each chapter.
        content.onChange(of: Needs(session: session.item.id, controls: voiceOver || switchControl), initial: true) { _, needs in
            session.keepsControls = needs.controls
        }
    }

    private struct Needs: Equatable {
        var session: PublicationRef
        var controls: Bool
    }
}

/// Escape on a keyboard, and the two-finger scrub VoiceOver has for it.
/// The keys that turn pages belong to the reader package. Without this
/// one, a keyboard had no way to the controls, or out.
private struct ReaderKeys: ViewModifier {
    let session: ReaderSession
    @Environment(AppRouter.self) private var router

    func body(content: Content) -> some View {
        content
            .background {
                Button(session.isShowingControls ? "Close" : "Show Controls") {
                    // An open panel is what Escape closes first. Appearance
                    // leaves the page behind it live, so this hears the key.
                    if session.panel != nil {
                        session.panel = nil
                    } else if session.isShowingControls {
                        router.closeReader()
                    } else {
                        session.toggleControls()
                    }
                }
                .keyboardShortcut(.escape, modifiers: [])
                .disabled(session.isSigningIn)
                .opacity(0)
                .accessibilityHidden(true)
            }
            .accessibilityAction(.escape) {
                router.closeReader()
            }
    }
}

private struct MiddleTapHandler: ViewModifier {
    let controller: ReaderController
    let session: ReaderSession

    func body(content: Content) -> some View {
        content.onChange(of: controller.middleTapCount) {
            session.toggleControls()
        }
    }
}

/// Lays the text out again when reading settings change.
private struct PreferencesApplier: ViewModifier {
    let session: ReaderSession
    @Environment(ReaderSettings.self) private var settings

    func body(content: Content) -> some View {
        let preferences = settings.preferences(for: session.item.settingsKey)
        content.onChange(of: preferences) { _, preferences in
            let controller = session.controller
            Task { await controller.setPreferences(preferences) }
        }
    }
}

private extension Locator {
    /// Whether two locations show the same page, ignoring details the
    /// reader fills in later, such as the position number.
    func isSamePlace(as other: Locator) -> Bool {
        href == other.href
            && abs((locations.progression ?? 0) - (other.locations.progression ?? 0)) < 0.0001
    }
}
