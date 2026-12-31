import Foundation
import Synchronization

/// What a source last said about a series and the chapters seen of it,
/// kept on the device so the series still shows, and the next chapter is
/// still known, when the server can't be reached, as when reading
/// downloaded chapters offline.
nonisolated enum SeriesCache {
    /// A chapter and where it stands in the series, counting from 1 in
    /// reading order, since chapters arrive a page at a time from either
    /// end and the order between pages is known only from that.
    struct KnownChapter: Codable, Hashable, Identifiable, Sendable {
        var position: Int
        var chapter: ChekAPI.SourceChapter

        var id: String { chapter.id }
    }

    struct Snapshot: Codable {
        var series: ChekAPI.SourceSeries
        /// How many chapters the source listed when last asked.
        var total: Int?
        /// The chapters seen so far, in reading order: whatever pages were
        /// loaded, not necessarily all of them.
        var chapters: [KnownChapter]
        var savedAt: Date

        /// The chapter after the one release `id` belongs to, if it's been
        /// seen. Positions count releases, so the next chapter starts past
        /// all of this one's.
        func chapter(after id: String) -> KnownChapter? {
            guard let current = chapter(containing: id) else { return nil }
            let next = current.position + max(current.chapter.releases?.count ?? 1, 1)
            return chapters.first { $0.position == next }
        }

        /// The chapter before the one release `id` belongs to, if it's
        /// been seen: the one whose releases end just where this one's start.
        func chapter(before id: String) -> KnownChapter? {
            guard let current = chapter(containing: id) else { return nil }
            return chapters.last { $0.position + max($0.chapter.releases?.count ?? 1, 1) == current.position }
        }

        /// The chapter release `id` belongs to.
        func chapter(containing id: String) -> KnownChapter? {
            chapters.first { $0.chapter.allReleases.contains { $0.id == id } }
        }
    }

    /// Application Support rather than Caches: a few kilobytes a series,
    /// and reading offline depends on it.
    static let root = URL.applicationSupportDirectory.appending(path: "SourceSeries", directoryHint: .isDirectory)

    private static func file(server: UUID, source: String, series: String) -> URL {
        root.appending(path: server.uuidString)
            .appending(path: hex(source))
            .appending(path: hex(series) + ".json")
    }

    /// Held while a file is read, added to and written back, so two pages
    /// arriving together can't each drop what the other added.
    private static let merging = Mutex(())

    @concurrent
    static func read(server: UUID, source: String, series: String) async -> Snapshot? {
        snapshot(server: server, source: source, series: series)
    }

    private static func snapshot(server: UUID, source: String, series: String) -> Snapshot? {
        guard let data = try? Data(contentsOf: file(server: server, source: source, series: series)) else { return nil }
        return try? JSONDecoder().decode(Snapshot.self, from: data)
    }

    /// Keeps the series, and adds `chapters` to the ones already kept.
    /// A chapter seen again replaces its old entry, and one at a position
    /// another now holds is dropped, as when a source renumbers.
    @concurrent
    static func merge(_ series: ChekAPI.SourceSeries, chapters: [KnownChapter], total: Int?, server: UUID, source: String) async {
        merging.withLock { _ in
            let kept = snapshot(server: server, source: source, series: series.id)?.chapters ?? []
            write(series, kept: kept, adding: chapters, total: total, server: server, source: source)
        }
    }

    private static func write(_ series: ChekAPI.SourceSeries, kept: [KnownChapter], adding chapters: [KnownChapter], total: Int?, server: UUID, source: String) {
        var kept = kept
        let ids = Set(chapters.map(\.chapter.id))
        let positions = Set(chapters.map(\.position))
        kept.removeAll { ids.contains($0.chapter.id) || positions.contains($0.position) }
        kept += chapters
        kept.sort { $0.position < $1.position }
        let snapshot = Snapshot(series: series, total: total, chapters: kept, savedAt: .now)
        let url = file(server: server, source: source, series: series.id)
        guard let data = try? JSONEncoder().encode(snapshot) else { return }
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: url, options: .atomic)
    }

    /// Like `merge`, keeping what's known of the series, or starting from
    /// `fallback` when nothing was kept yet. For checks that list chapters
    /// without loading the series.
    @concurrent
    static func mergeChapters(_ chapters: [KnownChapter], total: Int?, server: UUID, source: String, series fallback: ChekAPI.SourceSeries) async {
        merging.withLock { _ in
            let known = snapshot(server: server, source: source, series: fallback.id)
            write(known?.series ?? fallback, kept: known?.chapters ?? [], adding: chapters, total: total, server: server, source: source)
        }
    }

    static func removeAll(for server: UUID) {
        try? FileManager.default.removeItem(at: root.appending(path: server.uuidString))
    }

    private static func hex(_ text: String) -> String {
        Data(text.utf8).map { String(format: "%02x", $0) }.joined()
    }
}
