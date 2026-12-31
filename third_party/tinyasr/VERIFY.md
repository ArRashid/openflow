# Verification of the vendored TinyASR snapshot

Source: 25 files from `https://raw.githubusercontent.com/dkaraush/tinyasr/c2e03f26442ab2e4b9e14c3919a85eede2f86d84/...`

The vendored tree contains exactly the files listed below (all 25, byte-exact vs. the
pinned commit). `Cargo.lock` is absent (ignored by the vendored tree's own `.gitignore`,
generated locally by the release build).

| File | Bytes |
|---|---|
| .gitignore | 28 |
| Cargo.toml | 789 |
| include/tinyasr.h | 12693 |
| include/tinylid.h | 6956 |
| LICENSE | 11358 |
| README.md | 26774 |
| src/compat.rs | 4132 |
| src/context.rs | 23069 |
| src/fbank.rs | 6842 |
| src/ffi.rs | 22087 |
| src/file.rs | 19786 |
| src/kernels.rs | 286732 |
| src/lib.rs | 13293 |
| src/lid/ffi.rs | 12623 |
| src/lid/gemm.rs | 9801 |
| src/lid/mod.rs | 49462 |
| src/model.rs | 114293 |
| src/no_std_runtime.rs | 2397 |
| src/onnx.rs | 9121 |
| src/par.rs | 21490 |
| src/pool.rs | 4407 |
| src/session.rs | 32793 |
| src/text.rs | 15110 |
| src/tinypar.rs | 45375 |
| src/vad.rs | 5859 |
| src/zapformer.rs | 31631 |

25 files, total 645 KB (excluding the crate's own `Cargo.lock`, ignored).
Models are deliberately absent; see `models/catalog.json`.
