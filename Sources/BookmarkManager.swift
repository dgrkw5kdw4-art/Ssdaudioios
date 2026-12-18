import Foundation
import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// USB-C 외장 SSD 폴더의 Security-Scoped Bookmark 저장 · 복원 · 갱신 관리
final class BookmarkManager {
    private static let bookmarkKey = "ssd_music_root_bookmark_v1"
    private var activeRootURL: URL?

    func saveBookmark(for url: URL) throws {
        let accessed = url.startAccessingSecurityScopedResource()
        defer { if accessed { url.stopAccessingSecurityScopedResource() } }

        // iOS에서는 .minimalBookmark 또는 [] 사용 (macOS 전용 .withSecurityScope 생략)
        let data = try url.bookmarkData(
            options: [],
            includingResourceValuesForKeys: nil,
            relativeTo: nil
        )
        UserDefaults.standard.set(data, forKey: Self.bookmarkKey)
    }

    func resolveBookmark() -> (url: URL, isStale: Bool)? {
        guard let data = UserDefaults.standard.data(forKey: Self.bookmarkKey) else {
            return nil
        }
        var isStale = false
        do {
            let url = try URL(
                resolvingBookmarkData: data,
                options: [],
                relativeTo: nil,
                bookmarkDataIsStale: &isStale
            )
            return (url, isStale)
        } catch {
            print("Bookmark resolve failed:", error.localizedDescription)
            return nil
        }
    }

    func clearBookmark() {
        stopAccessingCurrent()
        UserDefaults.standard.removeObject(forKey: Self.bookmarkKey)
    }

    func startAccessing(_ url: URL) -> Bool {
        stopAccessingCurrent()
        let ok = url.startAccessingSecurityScopedResource()
        if ok {
            activeRootURL = url
        }
        return ok
    }

    func stopAccessingCurrent() {
        if let url = activeRootURL {
            url.stopAccessingSecurityScopedResource()
            activeRootURL = nil
        }
    }

    deinit {
        stopAccessingCurrent()
    }
}

/// 최초 1회 외장 SSD 폴더를 선택하는 UIDocumentPicker 래퍼
struct FolderPicker: UIViewControllerRepresentable {
    var onPick: (URL) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(onPick: onPick)
    }

    func makeUIViewController(context: Context) -> UIDocumentPickerViewController {
        let picker = UIDocumentPickerViewController(forOpeningContentTypes: [.folder], asCopy: false)
        picker.allowsMultipleSelection = false
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ uiViewController: UIDocumentPickerViewController, context: Context) {}

    final class Coordinator: NSObject, UIDocumentPickerDelegate {
        let onPick: (URL) -> Void

        init(onPick: @escaping (URL) -> Void) {
            self.onPick = onPick
        }

        func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
            guard let url = urls.first else { return }
            onPick(url)
        }
    }
}
