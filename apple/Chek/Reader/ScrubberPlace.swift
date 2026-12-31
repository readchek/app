import Foundation

/// What the reader says under its title about where you are.
///
/// Comics and PDFs have real page numbers. Text that reflows has positions
/// instead, which aren't pages you'd recognize, so it shows how far
/// through you are. Past the last page, on the chapter end, neither is
/// true any more: repeating "20 of 20" would say you're still on the last
/// page, so the label says the chapter is finished instead.
nonisolated enum ScrubberPlace: Equatable {
    case page(Int, of: Int)
    case progress(Double)
    case finished
    case none

    static func make(showsPages: Bool, position: Int, count: Int, progress: Double?, isAtChapterEnd: Bool) -> ScrubberPlace {
        if isAtChapterEnd {
            return .finished
        }
        if showsPages, count > 0 {
            return .page(position, of: count)
        }
        if let progress {
            return .progress(progress)
        }
        return .none
    }

    /// The same, in words for VoiceOver.
    var spoken: String {
        switch self {
        case .page(let position, let count): String(localized: "\(position) of \(count)")
        case .progress(let progress): progress.formatted(.percent.precision(.fractionLength(0)))
        case .finished: String(localized: "Finished")
        case .none: ""
        }
    }

    /// Where one VoiceOver swipe up or down on the slider goes: a page, or
    /// in text about a hundredth of the book, since a single position there
    /// can leave the percentage it says unchanged.
    static func stepped(from position: Int, forward: Bool, count: Int, showsPages: Bool) -> Int {
        let step = showsPages ? 1 : max(1, Int((Double(count) / 100).rounded(.up)))
        return min(max(position + (forward ? step : -step), 1), max(count, 1))
    }
}
