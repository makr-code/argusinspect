# Third-party notices

## LiteRT-LM

ARGUS packages the Android API and native runtime from
[`com.google.ai.edge.litertlm:litertlm-android:0.20.1`](https://github.com/google-ai-edge/LiteRT-LM).
The project is distributed by its authors under the
[Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).
The original LiteRT-LM `LICENSE` and `THIRD_PARTY_NOTICE.txt` are packaged in all APK variants
under `assets/THIRD_PARTY_NOTICES/`.

The dependency supplies runtime code for `arm64-v8a` and `x86_64` for the diagnostic benchmark and
the production read-only assistant dock. This repository does not
bundle, host, or download a language-model file. An operator who imports a `.litertlm` file into the
benchmark or assistant must verify the model's own license, provenance, redistribution terms, and
compatibility with LiteRT-LM and must supply a trusted SHA-256 checksum before import.
