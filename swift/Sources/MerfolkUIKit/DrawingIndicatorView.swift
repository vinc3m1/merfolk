// What MermaidUIView shows while a render it asked for has not come back after a second
// (docs/design/2026-12-01-render-limits.md): a small activity indicator and "Drawing…". Mirrors
// merfolk-android's DrawingIndicator.
#if canImport(UIKit)
import UIKit

/// The "still drawing" indicator: a small spinning indicator and `MermaidConfiguration.strings.drawing`
/// ("Drawing…"). In a placeholder it sits in the middle of the view, near its top when the view is tall;
/// over a diagram (a stream's last good one, kept while the next text renders) it is a pill at the top
/// trailing corner. The indicator stands still when Reduce Motion asks the system's to.
final class DrawingIndicatorView: UIView {
    private let spinner = UIActivityIndicatorView(style: .medium)
    private let label = UILabel()
    private static let gap: CGFloat = 8
    private static let padX: CGFloat = 10
    private static let padY: CGFloat = 6
    private static let margin: CGFloat = 8
    private static let maxOffset: CGFloat = 48

    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        // VoiceOver hears it as an announcement (MermaidUIView), not as an element to stop on.
        isAccessibilityElement = false
        accessibilityElementsHidden = true
        label.font = UIFont.preferredFont(forTextStyle: .footnote)
        label.adjustsFontForContentSizeCategory = true
        spinner.hidesWhenStopped = false
        addSubview(spinner)
        addSubview(label)
    }

    required init?(coder: NSCoder) { nil }

    /// The text beside the indicator.
    var text: String? { label.text }

    /// Lays the indicator out inside `bounds` of its view, in the colours of `dark`: a pill over what
    /// is shown (`overDiagram`), else in the middle of a placeholder.
    func place(in bounds: CGRect, dark: Bool, overDiagram: Bool, text: String, rightToLeft: Bool) {
        label.text = text
        let color = dark ? UIColor(red: 0xbd / 255.0, green: 0xc1 / 255.0, blue: 0xc6 / 255.0, alpha: 1) : UIColor(red: 0x5f / 255.0, green: 0x63 / 255.0, blue: 0x68 / 255.0, alpha: 1)
        label.textColor = color
        spinner.color = color
        let labelSize = label.sizeThatFits(CGSize(width: max(0, bounds.width - 60), height: .greatestFiniteMagnitude))
        let spin = spinner.intrinsicContentSize
        let height = max(spin.height, labelSize.height)
        let width = spin.width + Self.gap + labelSize.width
        let padX = overDiagram ? Self.padX : 0
        let padY = overDiagram ? Self.padY : 0
        let size = CGSize(width: width + 2 * padX, height: height + 2 * padY)
        let origin: CGPoint
        if overDiagram {
            let x = rightToLeft ? bounds.minX + Self.margin : bounds.maxX - Self.margin - size.width
            origin = CGPoint(x: x, y: bounds.minY + Self.margin)
            backgroundColor = dark ? UIColor(red: 0x20 / 255.0, green: 0x21 / 255.0, blue: 0x24 / 255.0, alpha: 0.93) : UIColor(white: 1, alpha: 0.93)
            layer.cornerRadius = size.height / 2
        } else {
            // In the middle of a short placeholder; near the top of a tall one, so it shows on screen.
            let middle = min(bounds.height / 2, Self.maxOffset)
            origin = CGPoint(x: bounds.minX + (bounds.width - size.width) / 2, y: max(bounds.minY, bounds.minY + middle - size.height / 2))
            backgroundColor = nil
            layer.cornerRadius = 0
        }
        frame = CGRect(origin: origin, size: size)
        // The indicator first in reading order: on the right in a right-to-left layout.
        let spinX = rightToLeft ? padX + labelSize.width + Self.gap : padX
        let labelX = rightToLeft ? padX : padX + spin.width + Self.gap
        spinner.frame = CGRect(x: spinX, y: padY + (height - spin.height) / 2, width: spin.width, height: spin.height)
        label.frame = CGRect(x: labelX, y: padY + (height - labelSize.height) / 2, width: labelSize.width, height: labelSize.height)
    }

    /// Shows it, turning, or hides it.
    func show(_ shown: Bool) {
        isHidden = !shown
        if shown && !UIAccessibility.isReduceMotionEnabled {
            if !spinner.isAnimating { spinner.startAnimating() }
        } else if spinner.isAnimating {
            spinner.stopAnimating()
        }
    }
}
#endif
