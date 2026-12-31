# third_party/tinyasr — vendored TinyASR

**Pinned commit:** `c2e03f26442ab2e4b9e14c3919a85eede2f86d84`

This directory is a code-only vendored snapshot of the TinyASR repository, taken at that
pin. The Rust crate has one source file per concern plus headers in `include/`; the four
model files (`models/*.tzf.gz`, `models/silero_vad.onnx.gz`, `models/tinypar.tpar.gz`,
`models/tinylid.bin.gz`, ~29 MB gzipped in total) are **deliberately not shipped in this
directory** and are never committed — they live in `models/` (gitignored) and are
downloaded from the pinned Hugging Face model revision described in
[`models/catalog.json`](../../models/catalog.json).

## Why vendored and not a submodule

RULES.md N1 asks for a submodule pinned at an exact commit at or after `ded454f`.
The full clone of `github.com/dkaraush/tinyasr` does not complete on this network
(~2 GB objects; tip-object fetches ~1.4 GB hang at ~280 s), and this git build
(2.56.1.windows.2) cannot upgrade/sparse-checkout the repository
(`cannot upgrade repository format: unknown extension sparsecheckout`);
`--filter=blob:none`, `--filter=tree:0` and sparse fetches all fail the same way.
RULES.md N2 sanctions the vendored-tree fallback for exactly this case.

The snapshot contains the `src/` Rust source, `include/` headers, the
`Cargo.toml`, the `LICENSE` (Apache-2.0), the `README.md` and `.gitignore`.
It is otherwise a byte-exact copy of the pinned commit tree; do not hand-edit it.

## Scope

The pinned commit includes `tinylid` (language detection, Phase 5 — unused in Phase 0.2)
and `tinypar` (paragraph splitting — optional, Phase 1+). Phase 0.2 wires only
`tinyasr` (recognizer + VAD): `tinyasr_load_file`, `tinyasr_session_new`,
`tinyasr_session_push`, `tinyasr_session_finish`, `tinyasr_session_lang`,
`tinyasr_set_threads`, `tinyasr_session_free`, `tinyasr_free`, `tinyasr_version`.

## Refresh path

If the network recovers (a clone completes) the submodule may be restored:

```bash
git submodule add https://github.com/dkaraush/tinyasr third_party/tinyasr
git -C third_party/tinyasr checkout c2e03f26442ab2e4b9e14c3919a85eede2f86d84
```

and then point the Gradle/Cargo build at the submodule path (it already expects
`third_party/tinyasr`). The vendored snapshot stays as-is otherwise — it matches
the pinned commit byte-for-byte, so the build is reproducible either way.

Verify a vendored snapshot against the pin by re-downloading the 25 files from
`https://raw.githubusercontent.com/dkaraush/tinyasr/c2e03f26442ab2e4b9e14c3919a85eede2f86d84/<path>`
and checking byte sizes (listed in `third_party/tinyasr/VERIFY.md`).
