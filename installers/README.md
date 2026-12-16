# ARGUS installation manifest

`manifest.yaml` is a versioned, build-time manifest for optional first-start components. It pins the
LiteRT-LM model to a Hugging Face revision, exact byte size and SHA-256 and identifies the GitHub
release API used for release packages. Package assets must end in `.arguspkg.zip` and have an asset
named `<package>.sha256`; arbitrary source-code ZIPs are ignored.

The Android app only performs metadata/availability requests automatically. The multi-gigabyte
model and package files are downloaded only after the user confirms the license, download size and
network-data warning. Downloads use private cache `.part` files and persisted offsets, support HTTP
Range resume, enforce expected lengths and HTTPS host restrictions, and are verified before import.
Cancellation keeps the partial model/package for resumption. A failed checksum deletes the completed
part.

After a schema update, keep `installers/manifest.yaml` and
`app/src/main/assets/installers/manifest.yaml` identical. Release checks use the unauthenticated
GitHub API and become non-blocking `unavailable` results on API, rate-limit or network failures.

## Initial release packages

`build-release-packages.ps1` builds two reproducible package assets from the parser-tested Biogas
demo:

- `argus-agent-skills-1.0.arguspkg.zip`: local package skills for permit research, installation
  inspection and human-reviewed proposal drafting. It retains the referenced `knowledge.yaml`,
  because package skills must only cite categories declared by their own complete package.
- `argus-bimschg-law-1.0.arguspkg.zip`: primary and technical-rule knowledge for BImSchG, AwSV,
  DüV, 12. BImSchV, TA Luft 2021 and TRAS 120. The package has no `skills.yaml`.

Each package contains a complete importable ARGUS v2 contract, receives a distinct package ID and
is emitted with a matching `<filename>.sha256` sidecar. The legal package is research support, not
legal advice, and retains all site-specific applicability and fictional-permit warnings from the
source package.
