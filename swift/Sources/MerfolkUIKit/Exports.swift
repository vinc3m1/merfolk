// MerfolkUIKit re-exports MerfolkCore, where the values a view takes and gives back live (MermaidStyle,
// MermaidOptions, MermaidFailure and the rest), so `import MerfolkUIKit` is the one import a UIKit host
// needs. MerfolkSwiftUI re-exports MerfolkUIKit in turn.
@_exported import MerfolkCore
