import ARKit
import PointNMapShared
import StreetComplete
import SwiftUI
import UIKit

/// AVIV: the camera of the long form's `AutoCapture` question, using the PointNMap SDK.
///
/// Kotlin can't call a Swift SDK, so this implements the Kotlin `AutoCaptureLauncher` interface
/// (commonMain `aviv/longform/AutoCapture.kt`) and is handed to Kotlin in `iOSApp.init`.
/// Ported from GoInfoGame-iOS `QuestOptions.AutoCaptureView` / `AutoCaptureSession`.
final class PointNMapAutoCaptureLauncher: NSObject, AutoCaptureLauncher {

    /// Scene reconstruction (a 3D mesh) and scene depth both need the LiDAR sensor, and
    /// AutoCapture needs both (GoInfoGame-iOS `LiDARDetection`).
    var isSupported: Bool {
        ARWorldTrackingConfiguration.isSupported
            && ARWorldTrackingConfiguration.supportsSceneReconstruction(.mesh)
            && ARWorldTrackingConfiguration.supportsFrameSemantics(.sceneDepth)
    }

    private var camera: UIViewController?
    private var dismissHandler: DismissHandler?

    func capture(
        attributes: [String: String],
        onResult: @escaping ([String: String]?) -> Void,
        onError: @escaping (String) -> Void
    ) {
        DispatchQueue.main.async {
            self.open(attributes: attributes, onResult: onResult, onError: onError)
        }
    }

    @MainActor
    private func open(
        attributes: [String: String],
        onResult: @escaping ([String: String]?) -> Void,
        onError: @escaping (String) -> Void
    ) {
        guard camera == nil else { return }
        // as in the iOS app, only the sidewalk class is measured
        guard let sidewalkClass = PointNMapConstants.SelectedAccessibilityFeatureConfig.classes
            .first(where: { $0.kind == .sidewalk })
        else {
            onError("Sidewalk detection is not available")
            return
        }
        AutoCaptureSession.prepare(selectedClass: sidewalkClass) { session in
            guard let session else {
                onError("The camera could not be prepared")
                return
            }
            self.present(session: session, attributes: attributes, onResult: onResult, onError: onError)
        }
    }

    @MainActor
    private func present(
        session: AutoCaptureSession,
        attributes: [String: String],
        onResult: @escaping ([String: String]?) -> Void,
        onError: @escaping (String) -> Void
    ) {
        guard let presenter = Self.topViewController() else {
            onError("The camera could not be opened")
            return
        }
        var finished = false
        let view = ARCameraViewBase(
            selectedClasses: session.selectedClasses.sorted(),
            selectedAttributesByClass: session.selectedAttributesByClass,
            onCaptureComplete: { [weak self] captureData in
                guard !finished else { return }
                finished = true
                self?.closeCamera()
                Self.process(captureData: captureData, session: session, attributes: attributes) { result in
                    switch result {
                    case .success(let tags): onResult(tags)
                    case .failure(let error): onError(error.localizedDescription)
                    }
                }
            }
        )
        .environmentObject(session.sharedAppData)
        .environmentObject(session.sharedAppContext)
        .environmentObject(session.segmentationPipeline)
        .environmentObject(session.sharedBaseSettings)

        let host = UIHostingController(rootView: view)
        // swiping the sheet down closes the camera without a capture
        let handler = DismissHandler { [weak self] in
            self?.camera = nil
            self?.dismissHandler = nil
            guard !finished else { return }
            finished = true
            Task { await AutoCaptureSession.releaseCaptureData(session.sharedAppData) }
            onResult(nil)
        }
        host.presentationController?.delegate = handler
        camera = host
        dismissHandler = handler
        presenter.present(host, animated: true)
    }

    @MainActor
    private func closeCamera() {
        camera?.dismiss(animated: true)
        camera = nil
        dismissHandler = nil
    }

    /// The measurements of one capture: OSM tag → value. Runs off the main thread, calls back on it.
    private static func process(
        captureData: CaptureData,
        session: AutoCaptureSession,
        attributes: [String: String],
        completion: @escaping @MainActor (Result<[String: String], Error>) -> Void
    ) {
        let selectedClasses = session.selectedClasses
        let isEnhancedAnalysisEnabled = session.sharedBaseSettings.isEnhancedAnalysisEnabled
        let segmentationAnnotationPipeline = session.segmentationAnnotationPipeline
        let sharedAppData = session.sharedAppData
        Task.detached(priority: .userInitiated) {
            do {
                let attributeEstimationPipeline = AttributeEstimationPipeline()
                let manager = AnnotationImageManager()
                var captureMeshData: (any CaptureMeshDataProtocol)? = nil
                if isEnhancedAnalysisEnabled {
                    guard let results = captureData.meshData?.captureMeshDataResults else {
                        throw NSError(
                            domain: "CaptureMeshDataErrorDomain", code: -1,
                            userInfo: [NSLocalizedDescriptionKey: "Mesh data is missing from capture data."]
                        )
                    }
                    captureMeshData = CaptureImageAndMeshData(
                        captureImageData: CaptureImageData(captureData.imageData),
                        captureMeshDataResults: results
                    )
                }
                try attributeEstimationPipeline.configure(
                    captureImageData: captureData.imageData,
                    captureMeshData: captureMeshData
                )
                try manager.configure(
                    selectedClasses: selectedClasses,
                    segmentationAnnotationPipeline: segmentationAnnotationPipeline,
                    captureImageData: captureData.imageData,
                    captureMeshData: captureMeshData,
                    isEnhancedAnalysisEnabled: isEnhancedAnalysisEnabled
                )
                let history = Array(await sharedAppData.captureDataQueue.snapshot())
                manager.setupAlignedSegmentationLabelImages(captureDataHistory: history)

                var tags: [String: String] = [:]
                for currentClass in selectedClasses {
                    let features = try manager.updateFeatureClass(accessibilityFeatureClass: currentClass)
                    for feature in features {
                        try attributeEstimationPipeline.processAttributeRequest(
                            accessibilityFeature: feature, attributes: Set(currentClass.kind.attributes)
                        )
                        attributeEstimationPipeline.clearPrerequisites()
                    }
                    for (key, osmTag) in attributes {
                        if let attribute = attribute(forPointMapperKey: key),
                           let value = features.first?.attributeValues.first(where: { $0.key == attribute }) {
                            tags[osmTag] = value.value?.primitiveValue.oswTagValue ?? "NA"
                        }
                    }
                }
                await AutoCaptureSession.releaseCaptureData(sharedAppData)
                let result = tags
                await MainActor.run { completion(.success(result)) }
            } catch {
                await AutoCaptureSession.releaseCaptureData(sharedAppData)
                await MainActor.run { completion(.failure(error)) }
            }
        }
    }

    /// The `auto_capture_attributes` keys of the workspace schema
    private static func attribute(forPointMapperKey key: String) -> AccessibilityFeatureAttribute? {
        switch key {
        case "ac_width": return .width
        case "ac_incline": return .runningSlope
        case "ac_cross_slope": return .crossSlope
        case "ac_surface_integrity": return .surfaceIntegrity
        case "ac_surface_disruption": return .surfaceDisruption
        case "ac_height_from_ground": return .heightFromGround
        case "ac_lidar_depth": return .lidarDepth
        default: return nil
        }
    }

    @MainActor
    private static func topViewController() -> UIViewController? {
        let window = UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap { $0.windows }
            .first { $0.isKeyWindow }
        var top = window?.rootViewController
        while let presented = top?.presentedViewController { top = presented }
        return top
    }
}

/// Tells when the user swiped the camera sheet away.
private final class DismissHandler: NSObject, UIAdaptivePresentationControllerDelegate {
    private let onDismiss: () -> Void
    init(onDismiss: @escaping () -> Void) { self.onDismiss = onDismiss }
    func presentationControllerDidDismiss(_ presentationController: UIPresentationController) {
        onDismiss()
    }
}

/// The PointNMap SDK objects for a camera session (GoInfoGame-iOS `AutoCaptureSession`).
final class AutoCaptureSession: @unchecked Sendable {
    /// TEMPORARY workaround from GoInfoGame-iOS, remove once the PointNMap teardown fix ships
    /// (see its pointnmap-camera-teardown.patch): the SDK never frees its `ARCameraManager`,
    /// which keeps the model and Metal context alive, so a new session per camera open leaks
    /// a full model each time. Reusing one configured session keeps it at one.
    @MainActor private static var reusable: AutoCaptureSession?

    let selectedClasses: [AccessibilityFeatureClass]
    let selectedAttributesByClass: [AccessibilityFeatureClass: Set<AccessibilityFeatureAttribute>]
    let sharedAppData: SharedBaseData
    let sharedAppContext = SharedBaseContext()
    let segmentationPipeline = SegmentationARPipeline()
    let sharedBaseSettings: SharedBaseSettings
    let segmentationAnnotationPipeline = SegmentationAnnotationPipeline()

    @MainActor
    private init(selectedClass: AccessibilityFeatureClass) {
        selectedClasses = [selectedClass]
        selectedAttributesByClass = [selectedClass: Set(selectedClass.kind.attributes)]
        sharedAppData = SharedBaseData()
        sharedBaseSettings = SharedBaseSettings(isEnhancedAnalysisEnabled: true)
    }

    /// The configured session, or nil if setting it up failed. Loading the CoreML model takes
    /// seconds, so it is done off the main thread.
    @MainActor
    static func prepare(selectedClass: AccessibilityFeatureClass, completion: @escaping @MainActor (AutoCaptureSession?) -> Void) {
        if let reusable {
            completion(reusable)
            return
        }
        let session = AutoCaptureSession(selectedClass: selectedClass)
        Task.detached(priority: .userInitiated) {
            let configured: Bool
            do {
                try session.sharedAppContext.configure()
                try session.segmentationPipeline.configure()
                try session.segmentationAnnotationPipeline.configure()
                configured = true
            } catch {
                print("[AutoCapture] setup failed: \(error)")
                configured = false
            }
            await MainActor.run {
                if configured { reusable = session }
                completion(configured ? session : nil)
            }
        }
    }

    /// Drops the camera frames and last capture the SDK keeps once a capture was processed.
    static func releaseCaptureData(_ sharedAppData: SharedBaseData) async {
        await sharedAppData.refreshQueue()
        await MainActor.run { sharedAppData.refreshData() }
    }
}
