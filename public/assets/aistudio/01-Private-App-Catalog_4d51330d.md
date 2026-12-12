# Private Android app catalog · native update rehearsal

Build a native Kotlin prototype for a relative who wants to receive private apps without a developer account. Concentrate on the Android client and update experience. We already have an in-memory catalog policy model. Do not build a backend. Use min SDK 28 for this prototype. Deliver in two independently runnable milestones.

## 1 · Browse and control access

Use a fake repository with a controllable clock and separate interfaces for discovery, authorization, artifact retrieval and installation. Include a demo drawer for acting as publisher, recipient or offline device. Rowan has a phone and tablet in Home and Garden. Jules has Home only. Both collections contain different apps named Pantry Cards. Give them distinct package IDs, icons and publishers. Show available updates first. Details show version, size, compatibility, publisher, release notes and verification state. Use progressive disclosure for help.

Show a nonfunctional QR illustration for a landing page. Simulate separate identity confirmation, owner approval and a device-bound single-use enrollment expiring in 60 seconds. A copied link alone grants nothing. Test simultaneous redemption, expiry and cancellation. No camera, real token, server or QR secret.

Start a Garden transfer and withdraw Garden before it finishes. Recheck permission at download. Clear private listings, search, detail and pending grants on both devices. Preserve Home and Jules. Simulate a revoked tablet with the phone still active. Reopening an old link must fail closed. Explain that installed copies remain. Show offline status honestly. Model progress, cancellation, retry, expired access and switching apps mid-transfer. Preserve one active job per package across rotation. Distinguish authorization from installer success.

## 2 · Prove a real Android update independently

Include a tiny companion fixture app with version codes 10 and 11, one demo package ID and the same local disposable debug signer. Seed three saved cards in 10. Edit one and add a fourth. Install 11 over 10 on a disposable emulator using the standard Android development tools. Record package, certificate digest, APK digests and exact before/after card values. Cold launch offline. Use a higher-code rescue build with the earlier behavior and compatible storage if feasible. Never uninstall to manufacture a pass.

Keep the catalog installer simulated by default. Document the boundary to a future system-confirmed installer. Do not request silent installation, device administration, broad package visibility or accessibility services. Inject digest mismatch, changed signer, lower version, low space and user cancellation. Each must leave the working install and cards intact. A development-tool update proves package continuity only. Report catalog delivery, actual system prompts and background checks separately. No real GitHub or Obtainium credentials.

## Android delivery contract

Work in a new Android Studio project with a unique demo application ID and a visibly distinct app label and icon. Use Kotlin, Jetpack Compose, Material 3 and a version-pinned Gradle wrapper. Record JDK, SDK, plugin and library versions. Target API 36 for this exercise. Prefer stock Android and no Play Services dependency. Make it runnable offline after dependency setup. Use fictional fixtures, app-private demo storage and a reset control. No existing repositories, real accounts, signing material, analytics, network services, publication or production changes. No WebView substitute.

Use compact and expanded layouts, 48 dp touch targets, TalkBack labels, logical focus, readable contrast, 200% font scaling, system Back, edge-to-edge insets and keyboard-safe editing. Verify on a compact phone and tablet or resizable emulator. Record device/API and distinguish recreation, background process death and force-stop. Separate pure Kotlin logic from platform adapters. Include JVM tests and instrumented Compose tests. Run lint, unit tests, debug assembly and connected tests where possible. List exact Gradle tasks, failures, skips and any manual steps. Label simulated results.

Return editable source including wrapper, dependency and asset notices, a short README, debug APKs if built with SHA-256 hashes, screenshots, test matrix and an integration map naming reusable classes and assumptions. Exclude keys, secrets, local.properties, caches and build directories from the source archive. Refine the biggest observed friction, rerun affected tests and show before/after evidence. If your environment cannot compile Android, return the project and identify unverified steps. Do not substitute a web mockup.
