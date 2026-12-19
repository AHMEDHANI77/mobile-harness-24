# CodeBridge CB1 protocol

CB1 is the text protocol an AI response uses to describe one atomic set of
project file operations for Mobile Harness. Phase 1 implements only parsing
and validation; it does not write to a workspace.

## Example

```text
<<<CB1:BEGIN nonce="7f3a" tx="7f3a-3">>>
<<<CB1:FILE op="create" path="src/main.py">>>
print("Hello")
<<<CB1:END_FILE nonce="7f3a">>>
<<<CB1:FILE op="update" path="src/app.kt" base="9c41be02aa17">>>
fun main() = println("Hello")
<<<CB1:END_FILE nonce="7f3a">>>
<<<CB1:FILE op="rename" path="old/Name.kt" to="new/Name.kt">>>
<<<CB1:FILE op="delete" path="dead/File.kt">>>
<<<CB1:END nonce="7f3a" ops="4">>>
```

## Grammar rules

- One directive per line. Attributes are double-quoted; unknown or duplicate
  attributes are rejected.
- `BEGIN` requires `nonce`; `tx` is optional.
- `FILE` requires `op` and `path`.
  - `op="create"` and `op="update"` carry a full text body ending with
    `END_FILE`.
  - `op="rename"` requires `to` and has no body.
  - `op="delete"` has no body.
  - `base` is allowed only on `update` and is 12 lowercase hex characters:
    the first 12 characters of the SHA-256 of the file content the model was
    shown. A later apply phase must stop if the current file no longer
    matches it.
- `END_FILE` and `END` must repeat the BEGIN `nonce`.
- `END` requires `ops`, which must equal the number of FILE operations.
- Surrounding prose is allowed, but exactly one matching protocol block must
  be present. When an expected nonce is known, quoted examples with another
  nonce are ignored.
- Blank lines between operations are allowed. Other text inside the
  transaction is rejected.

## Content and escaping

- The body is every line between the FILE header and END_FILE.
- The line terminator immediately before END_FILE is a delimiter, not file
  content. An empty body is an empty file. To end a file with a newline, add
  one extra blank line before END_FILE.
- A content line that literally starts with `<<<CB1:` is written as
  `<<<\\CB1:`. The parser removes exactly that escape backslash; all other
  backslashes are preserved.
- Text only: NUL and control characters other than tab/newline/carriage
  return are rejected. Binary files are out of scope for CB1 text blocks.

## Paths and limits

- Paths are project-relative, use `/`, and may use arbitrary text-file
  extensions.
- Absolute paths, backslashes, empty segments, `.`/`..` segments, trailing
  dots/spaces, colons, reserved characters, and control characters are
  rejected.
- Protected paths such as `.git/**`, `.env*`, `local.properties`, keystores,
  and private keys are rejected by the protocol validator.
- Duplicate paths (including case-fold duplicates), rename targets that
  collide with another affected path, and file/child conflicts in one
  transaction are rejected.
- Default limits: 50 operations, 512 KiB per file, 2 MiB total content,
  240 characters per path, 100 characters per path segment.

Filesystem existence checks, canonicalization, symlink checks, diff preview,
backup/rollback/undo, and trust classification are later phases. CB1 parsing
alone must never be treated as permission to write or execute anything.
