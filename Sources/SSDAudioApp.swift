import SwiftUI
import AVFoundation

@main
struct SSDAudioApp: App {
    @StateObject private var store = AudioPlayerStore()

    init() {
        configureAudioSession()
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(store)
                .preferredColorScheme(.dark)
                .onAppear {
                    store.restoreSavedSSD()
                }
        }
    }

    private func configureAudioSession() {
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playback, mode: .default, options: [])
            try session.setActive(true)
        } catch {
            print("AVAudioSession setup error:", error.localizedDescription)
        }
    }
}
