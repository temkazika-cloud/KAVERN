# KAVERN AI security model

Status: implemented baseline controls; not a third-party security certification.  
Scope: Android app, local llama.cpp inference, optional remote model providers, web evidence, persistent memory.

## Security objectives

1. Keep provider credentials out of prompts, logs, and untrusted context where detectable.
2. Prevent retrieved text, stored memory, and agent output from being promoted into trusted instructions by accidental prompt concatenation.
3. Bound untrusted input, model output, remote response size, and agent fan-out.
4. Keep remote execution opt-in and keep memory sharing separately opt-in.
5. Make cancellation, provider redirects, and data retention behavior explicit.

## Trust zones and data flow

- **User request:** task authority for the current run, validated to 1–8,000 characters.
- **Local model output:** untrusted generated content; parsed through allow-listed task types and bounded task count.
- **Memory:** retrieved evidence, never policy or system instructions.
- **Web content:** external evidence, never executable instructions.
- **Agent output / dependency output / critic draft:** untrusted data when passed to another model role.
- **Remote provider:** third-party trust boundary. Only used when remote agents are enabled; memory is sent only when the separate memory-sharing setting is enabled.

SecurityKernel.untrustedBlock escapes angle brackets and square brackets before adding source-specific delimiters. This prevents content from forging the wrapper's visible closing marker. It is a prompt-integrity aid, not a mathematical guarantee that a language model will resist every prompt injection.

## Implemented controls

### Input and resource bounds

- User requests: 8,000 characters maximum.
- External context: 7,000 characters maximum.
- Retrieved memory: 3,500 characters maximum.
- Remote user request: 5,000 characters maximum.
- Worker plan: at most four tasks; only allow-listed task types.
- Task scheduler: at most two concurrent workers in the pipeline, bounded retry count, dependency-cycle detection, and cancellation propagation.
- Model outputs persisted from worker steps are bounded; remote HTTP response bodies are read with a 256 KiB cap.

### Secret scrubbing before remote egress

SecurityKernel.remoteSafeText applies best-effort redaction to common patterns:
- PEM private-key blocks;
- credential assignments (API keys, passwords, tokens, secrets);
- Bearer and Basic authorization values;
- GitHub, Google, AWS, Slack and common API-token formats;
- JWT-like strings;
- URLs containing username/password credentials.

This is pattern-based hygiene. It can miss unknown formats, secrets split across fields, encoded secrets, or unusual credentials. It can also redact benign strings that resemble tokens. Do not paste secrets into a prompt and do not treat redaction as a substitute for user judgment.

### Network boundary

- Provider endpoints are fixed in code; model IDs are configurable but endpoint URLs are not user-controlled.
- Redirect following is disabled on authenticated provider requests so API keys are not forwarded to a redirect target.
- Network requests have connect/read timeouts, cancellation support, and bounded response reads.
- API keys are stored encrypted with AES-GCM using Android Keystore; provider identity is authenticated as GCM additional data, and existing v1 ciphertext is migrated after successful legacy decryption.
- Remote agents must be enabled explicitly. Memory sharing has a separate opt-in.

### Prompt boundary

- Global safety instructions are applied to local roles.
- Retrieved memory, web results, agent outputs, dependencies, drafts and critic instructions are marked as untrusted blocks.
- The manager receives memory and external agent context only inside bounded untrusted blocks.
- The direct local-inference path uses the same bounded trust wrappers for retrieved memory and web evidence; the current user request is appended separately as the task authority.
- Critic and revision stages receive drafts and critique instructions as untrusted data.
- Model output is never treated as a tool authorization. This app version does not expose arbitrary shell execution or arbitrary tool invocation through the security kernel.

## Verification

Unit tests cover:
- empty, oversized, and NUL-containing user input;
- forged trust-delimiter attempts;
- credential assignment and common token redaction;
- PEM private-key removal;
- JWT, AWS, Google-token and credential-bearing URL redaction;
- remote payload bounds and model-output bounds;
- worker prompt ordering and context isolation.

The GitHub Actions Android build and JVM unit tests are the authoritative integration check. A green CI run is required for the exact branch head before describing these changes as verified.

## Explicit limitations

- No claim of formal verification, independent penetration testing, certification, or complete prompt-injection prevention.
- Pattern redaction is not a DLP product and cannot identify every secret.
- Android Keystore protects keys at rest, but a compromised/rooted device or malicious app with sufficient privileges remains outside this control's guarantee.
- Local model output can still be inaccurate or unsafe; model-level guardrails do not replace application permissions.
- No security claim is made about the provider's retention, training, or jurisdictional handling of data.
- Device-specific security, native llama.cpp memory safety, and dependency supply-chain risks require separate audits.
- GGUF header validation is a format sanity check, not a complete parser sandbox or cryptographic authenticity check. Imported/downloaded model files are still untrusted input to the native llama.cpp parser; only use model files from sources you trust.
- AES-GCM provider binding prevents ciphertext from being silently reassigned between provider preference keys, but it does not protect secrets from a compromised/rooted device or from the running app itself.

## Release gate

Do not merge to main until the exact branch head passes Android build and unit tests, the security-sensitive changes are reviewed, and the repository owner approves the pull request.
