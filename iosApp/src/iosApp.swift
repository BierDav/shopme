import KotlinModules
import SwiftUI
import Vision
import VisionKit
import AVFoundation

struct ComposeView: UIViewControllerRepresentable {
    let scan: (@escaping (String?) -> Void) -> Void
    func makeUIViewController(context: Context) -> some UIViewController {
        ViewControllerKt.ViewController { completion in
            scan { value in _ = completion(value) }
        }
    }
    func updateUIViewController(_ uiViewController: UIViewControllerType, context: Context) {}
}

private struct Scanner: UIViewControllerRepresentable {
    let finish: (String?) -> Void

    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        let finish: (String?) -> Void
        init(_ finish: @escaping (String?) -> Void) { self.finish = finish }

        func dataScanner(_ scanner: DataScannerViewController, didAdd items: [RecognizedItem], allItems: [RecognizedItem]) {
            for case .barcode(let barcode) in items {
                if let value = barcode.payloadStringValue {
                    scanner.stopScanning()
                    finish(value)
                    return
                }
            }
        }

        func dataScanner(_ scanner: DataScannerViewController, becameUnavailableWithError error: DataScannerViewController.ScanningUnavailable) {
            finish("")
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator(finish) }
    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(recognizedDataTypes: [.barcode(symbologies: [.qr])],
                                               recognizesMultipleItems: false, isHighlightingEnabled: true)
        scanner.delegate = context.coordinator
        DispatchQueue.main.async {
            do { try scanner.startScanning() } catch { finish("") }
        }
        return scanner
    }
    func updateUIViewController(_ controller: DataScannerViewController, context: Context) {}
    static func dismantleUIViewController(_ controller: DataScannerViewController, coordinator: Coordinator) {
        controller.stopScanning()
    }
}

struct ContentView: View {
    @State private var callback: ((String?) -> Void)?
    @State private var scanning = false

    private func finish(_ value: String?) {
        let done = callback
        callback = nil
        scanning = false
        done?(value)
    }

    var body: some View {
        ZStack {
            // Until the first frame of Compose, which goes on from here.
            Color("LaunchBackground")
            Image(decorative: "LaunchMark")
            ComposeView { done in
                Task { @MainActor in
                    guard DataScannerViewController.isSupported,
                          await AVCaptureDevice.requestAccess(for: .video),
                          DataScannerViewController.isAvailable else {
                        done("")
                        return
                    }
                    callback = done
                    scanning = true
                }
            }
        }.ignoresSafeArea()
        .sheet(isPresented: $scanning, onDismiss: { finish(nil) }) {
            NavigationStack {
                Scanner(finish: finish)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button(role: .cancel, action: { finish(nil) }) { Image(systemName: "xmark") }
                        }
                    }
            }
        }
    }
}

@main
struct iosApp: App {
    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
