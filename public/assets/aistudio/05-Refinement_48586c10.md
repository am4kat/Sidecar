# Second pass · Android refinement and handback

Continue with the original brief and the exact first-pass source. Work on a separate revision. Preserve the initial APK hash, screenshots, package IDs, fixtures and expected behavior. For black-box QA only, refine the test harness and report, never the supplied app.

Build from a fresh checkout. Report JDK, Gradle, Android Gradle Plugin, Kotlin and SDK versions, exact commands, warnings, unresolved dependencies and whether a prewarmed build works offline. Compare the merged manifest with the feature requirements. Remove unjustified permissions and exported components from your own demo. Keep user data, signing secrets, telemetry and network integrations out.

Pick the most consequential failed case and the highest-friction interaction. Reproduce them on the unchanged first build. Write regression tests, make the smallest effective corrections and rerun the original matrix. Cover Back, rotation, keyboard insets, large text, TalkBack, device resizing, offline launch, interrupted operations and process recreation. Separate physical device, emulator, simulated and unrun results. Record tap counts for the frequent journey and frame or startup measurements only if actually observed.

Return versioned editable source and a change summary. Include installable debug builds where applicable, SHA-256 hashes, build instructions, notices, before/after captures with identical fixtures, pass/fail counts, skipped checks, known defects and a short integration guide. Mark each reusable class, platform dependency and fake to replace. Keep the project runnable without private infrastructure. Never sign with production keys or publish.
