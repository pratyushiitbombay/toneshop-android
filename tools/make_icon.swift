import AppKit
// Run: swift android/tools/make_icon.swift Resources/AppIcon.icon/Assets/dark.png android/app/src/main/res
// Android adaptive icon from the Mac icon layer (unchanged artwork): the art is scaled so the gold bars sit in the
// 66 dp safe circle, and its own edge pixels are stretched outward to fill the 108 dp layer (the background is a
// top-to-bottom gradient, identical across, so the stretch is invisible). Also a monochrome layer for themed icons.
let src = NSImage(contentsOfFile: CommandLine.arguments[1])!
var rect = CGRect(x: 0, y: 0, width: 1024, height: 1024)
let art = src.cgImage(forProposedRect: &rect, context: nil, hints: nil)!
let outDir = CommandLine.arguments[2]
let artDp: CGFloat = 74   // art size inside the 108 dp layer
let dens: [(String, CGFloat)] = [("mdpi", 1), ("hdpi", 1.5), ("xhdpi", 2), ("xxhdpi", 3), ("xxxhdpi", 4)]
func save(_ ctx: CGContext, _ path: String) {
    let rep = NSBitmapImageRep(cgImage: ctx.makeImage()!)
    try! rep.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: path))
}
func crop(_ r: CGRect) -> CGImage { art.cropping(to: r)! }
for (name, k) in dens {
    let n = Int(108 * k), s = artDp * k, off = (CGFloat(n) - s) / 2
    let cs = CGColorSpace(name: CGColorSpace.sRGB)!
    let ctx = CGContext(data: nil, width: n, height: n, bitsPerComponent: 8, bytesPerRow: 0, space: cs, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    ctx.interpolationQuality = .high
    let N = CGFloat(n)
    // edges (CG origin bottom-left; image row 0 = top)
    ctx.draw(crop(CGRect(x: 0, y: 0, width: 1, height: 1024)), in: CGRect(x: 0, y: off, width: off + 1, height: s))            // left
    ctx.draw(crop(CGRect(x: 1023, y: 0, width: 1, height: 1024)), in: CGRect(x: off + s - 1, y: off, width: off + 1, height: s)) // right
    ctx.draw(crop(CGRect(x: 0, y: 0, width: 1024, height: 1)), in: CGRect(x: off, y: off + s - 1, width: s, height: off + 1))   // top
    ctx.draw(crop(CGRect(x: 0, y: 1023, width: 1024, height: 1)), in: CGRect(x: off, y: 0, width: s, height: off + 1))          // bottom
    ctx.draw(crop(CGRect(x: 0, y: 0, width: 1, height: 1)), in: CGRect(x: 0, y: off + s - 1, width: off + 1, height: off + 1))
    ctx.draw(crop(CGRect(x: 1023, y: 0, width: 1, height: 1)), in: CGRect(x: off + s - 1, y: off + s - 1, width: off + 1, height: off + 1))
    ctx.draw(crop(CGRect(x: 0, y: 1023, width: 1, height: 1)), in: CGRect(x: 0, y: 0, width: off + 1, height: off + 1))
    ctx.draw(crop(CGRect(x: 1023, y: 1023, width: 1, height: 1)), in: CGRect(x: off + s - 1, y: 0, width: off + 1, height: off + 1))
    ctx.draw(art, in: CGRect(x: off, y: off, width: s, height: s))
    _ = N
    let dir = "\(outDir)/mipmap-\(name)"
    try? FileManager.default.createDirectory(atPath: dir, withIntermediateDirectories: true)
    save(ctx, "\(dir)/ic_launcher_foreground.png")
    // monochrome: gold = opaque white, background = clear
    let mono = CGContext(data: nil, width: n, height: n, bitsPerComponent: 8, bytesPerRow: n * 4, space: cs, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    let full = ctx.makeImage()!
    let px = NSBitmapImageRep(cgImage: full)
    let buf = mono.data!.bindMemory(to: UInt8.self, capacity: n * n * 4)
    for y in 0..<n { for x in 0..<n {
        let c = px.colorAt(x: x, y: y)!.usingColorSpace(.sRGB)!
        let lum = 0.3 * c.redComponent + 0.59 * c.greenComponent + 0.11 * c.blueComponent; let gold = max(0, min(1, max((lum - 0.22) / 0.12, ((c.redComponent - c.blueComponent) - 0.1) / 0.12)))
        let a = UInt8(gold * 255)
        let i = (y * n + x) * 4   // mono buffer row 0 = top (same as colorAt)
        buf[i] = a; buf[i + 1] = a; buf[i + 2] = a; buf[i + 3] = a
    } }
    save(mono, "\(dir)/ic_launcher_monochrome.png")
    // legacy full icon (only used below Android 8; kept tidy)
    let leg = CGContext(data: nil, width: Int(48 * k), height: Int(48 * k), bitsPerComponent: 8, bytesPerRow: 0, space: cs, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    leg.interpolationQuality = .high
    leg.draw(art, in: CGRect(x: 0, y: 0, width: 48 * k, height: 48 * k))
    save(leg, "\(dir)/ic_launcher.png")
}
print("ok")
