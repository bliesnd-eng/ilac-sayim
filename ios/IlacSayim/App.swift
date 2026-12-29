import SwiftUI

@main
struct IlacSayimApp: App {
    var body: some Scene {
        WindowGroup {
            Kok().ignoresSafeArea()
        }
    }
}

private struct Kok: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> AnaEkran { AnaEkran() }
    func updateUIViewController(_ vc: AnaEkran, context: Context) {}
}
