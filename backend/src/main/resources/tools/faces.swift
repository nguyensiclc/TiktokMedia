// Finds what a picture is about, with macOS Vision: one line per box, "kind x y w h confidence",
// x / y / w / h in 0..1 with y measured from the TOP. kind = face, human (whole person) or object (salient region).
// Usage: faces <image>
import Foundation
import Vision

guard CommandLine.arguments.count == 2 else { exit(2) }
let handler = VNImageRequestHandler(url: URL(fileURLWithPath: CommandLine.arguments[1]), options: [:])
let faces = VNDetectFaceRectanglesRequest()
let humans = VNDetectHumanRectanglesRequest()
humans.upperBodyOnly = false
let salient = VNGenerateObjectnessBasedSaliencyImageRequest()
do { try handler.perform([faces, humans, salient]) } catch { FileHandle.standardError.write("\(error)\n".data(using: .utf8)!); exit(1) }

func emit(_ kind: String, _ r: CGRect, _ c: Float) {
    print(String(format: "%@ %.4f %.4f %.4f %.4f %.3f", kind, r.minX, 1 - r.maxY, r.width, r.height, c))
}
for f in faces.results ?? [] { emit("face", f.boundingBox, f.confidence) }
for h in humans.results ?? [] { emit("human", h.boundingBox, h.confidence) }
for o in salient.results?.first?.salientObjects ?? [] { emit("object", o.boundingBox, o.confidence) }
