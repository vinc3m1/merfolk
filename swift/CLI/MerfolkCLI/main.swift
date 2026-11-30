// The `merfolk` command line's entry point: `swift run MerfolkCLI check [--json] [--strict] [file ...]`, or
// the binary `swift build -c release --product MerfolkCLI` makes. Not a product of the package: what apps
// get from it does not change. Port changes line by line to
// kotlin/merfolk-cli/src/main/kotlin/com/makeramen/merfolk/cli/Main.kt.

import Foundation
import MerfolkCheck

let input = CheckInput(
    stdin: { [UInt8](FileHandle.standardInput.readDataToEndOfFile()) },
    file: { path in
        var isDirectory: ObjCBool = false
        guard FileManager.default.fileExists(atPath: path, isDirectory: &isDirectory), !isDirectory.boolValue,
            let data = FileManager.default.contents(atPath: path)
        else { return nil }
        return [UInt8](data)
    }
)
let result = Check.run(Array(CommandLine.arguments.dropFirst()), input)
FileHandle.standardOutput.write(Data(result.stdout.utf8))
FileHandle.standardError.write(Data(result.stderr.utf8))
exit(result.exit)
