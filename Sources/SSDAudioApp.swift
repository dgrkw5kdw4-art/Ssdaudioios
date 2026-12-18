import SwiftUI
import AVFoundation
import UIKit

@main
struct SSDAudioApp: App {
    @StateObject private var store = AudioPlayerStore()

    init() {
        configureAudioSession()
        configureHiFiAppearance()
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

    /// Hi-Fi 오디오 기기 스타일: 딥 매트 차콜 배경 · 브러시드 다크 그레이 바 · 샴페인 골드 포인트
    private func configureHiFiAppearance() {
        let background = UIColor(red: 0x12 / 255, green: 0x12 / 255, blue: 0x14 / 255, alpha: 1)
        let gunmetal = UIColor(red: 0x1A / 255, green: 0x1B / 255, blue: 0x1E / 255, alpha: 1)
        let brushed = UIColor(red: 0x22 / 255, green: 0x23 / 255, blue: 0x28 / 255, alpha: 1)
        let border = UIColor(red: 0x33 / 255, green: 0x35 / 255, blue: 0x3C / 255, alpha: 1)
        let gold = UIColor(red: 0xD4 / 255, green: 0xAF / 255, blue: 0x37 / 255, alpha: 1)
        let ivory = UIColor(red: 0xF2 / 255, green: 0xEF / 255, blue: 0xE9 / 255, alpha: 1)
        let muted = UIColor(red: 0x9A / 255, green: 0x9C / 255, blue: 0xA2 / 255, alpha: 1)

        UITableView.appearance().backgroundColor = background
        UITableView.appearance().separatorColor = border
        UITableViewCell.appearance().backgroundColor = gunmetal

        let tabAppearance = UITabBarAppearance()
        tabAppearance.configureWithOpaqueBackground()
        tabAppearance.backgroundColor = brushed
        tabAppearance.shadowColor = border
        UITabBar.appearance().standardAppearance = tabAppearance
        if #available(iOS 15.0, *) {
            UITabBar.appearance().scrollEdgeAppearance = tabAppearance
        }
        UITabBar.appearance().tintColor = gold
        UITabBar.appearance().unselectedItemTintColor = muted

        let navAppearance = UINavigationBarAppearance()
        navAppearance.configureWithOpaqueBackground()
        navAppearance.backgroundColor = gunmetal
        navAppearance.shadowColor = border
        navAppearance.titleTextAttributes = [.foregroundColor: ivory]
        navAppearance.largeTitleTextAttributes = [.foregroundColor: ivory]
        UINavigationBar.appearance().standardAppearance = navAppearance
        UINavigationBar.appearance().scrollEdgeAppearance = navAppearance
        UINavigationBar.appearance().tintColor = gold
    }
}
