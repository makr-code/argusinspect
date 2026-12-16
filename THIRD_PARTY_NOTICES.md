# Third-party notices

## LiteRT-LM

Debug builds of ARGUS package the Android API and native runtime from
[`com.google.ai.edge.litertlm:litertlm-android:0.18.0`](https://github.com/google-ai-edge/LiteRT-LM).
The project is distributed by its authors under the
[Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).
The original LiteRT-LM `LICENSE` and `THIRD_PARTY_NOTICE.txt` are packaged in debug APKs under
`assets/THIRD_PARTY_NOTICES/`. Release builds only compile benchmark source against the API and do
not package the LiteRT-LM runtime or its native libraries.

The debug dependency supplies runtime code for `arm64-v8a` and `x86_64` for both the diagnostic
benchmark and the debug-only Phase 1 read-only assistant. This repository does not
bundle, host, or download a language-model file. An operator who imports a `.litertlm` file into the
debug-only benchmark must verify the model's own license, provenance, redistribution terms, and
compatibility with LiteRT-LM and must supply a trusted SHA-256 checksum before import.
