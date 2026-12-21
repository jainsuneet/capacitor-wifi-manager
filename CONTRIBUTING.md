# Contributing

Thank you for helping improve Capacitor Wi-Fi Manager. Contributions to documentation, bug reports, tests, and native implementations are welcome.

## Before You Start

- Search existing issues and pull requests before opening a new one.
- For a substantial change or new public API, open an issue first to discuss behavior and platform support.
- Follow the [Code of Conduct](CODE_OF_CONDUCT.md).

## Development Setup

Requirements:

- Node.js 20 or later and npm
- Android Studio and an Android SDK for Android changes
- Xcode and the iOS SDK for iOS changes

Install dependencies and run the package checks:

```sh
npm install
npm run typecheck
npm run build
npm pack --dry-run
```

Use a physical device for Wi-Fi connection and scan testing. Simulator networking does not reproduce all platform Wi-Fi behavior.

## Implementation Guidelines

- Keep the TypeScript definitions, Android implementation, iOS implementation, and README consistent.
- Document behavior that differs between platforms and return clear error codes for unsupported operations.
- Use public platform APIs and request only permissions needed by the operation.
- Respect operating-system restrictions and user consent; do not use private APIs or bypass system Wi-Fi prompts.
- Do not log or include Wi-Fi passwords, access tokens, or other credentials in issues, tests, or pull requests.
- Add or update tests when practical. For native behavior that cannot be covered by automated tests, include device and OS details with manual test results.

## Pull Requests

Keep each pull request focused. Describe the behavior change, supported platforms, relevant OS versions, and any limitations. Update user documentation when changing API behavior, permissions, setup, or errors. Complete the pull-request checklist and make sure typecheck and build pass before requesting review.

Contributions are provided under the project's Apache License 2.0 unless a separate written agreement applies.
