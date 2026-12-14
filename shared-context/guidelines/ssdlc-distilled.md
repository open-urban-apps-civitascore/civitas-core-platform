<!-- VENDORED from agent-context@bc5989ac — DO NOT EDIT HERE.
     Change it in civitas-connect/civitas-core/civitas-core-v2/agent-context, then run ./sync-to-targets.sh -->

<!-- COPY — DO NOT EDIT HERE. Refresh with ./sync-guidelines.sh
     Source: documentation@b2f4fbf5 · version next · Development/security/ssdlc-distilled.md
     Raw:    https://gitlab.com/civitas-connect/civitas-core/documentation/-/raw/b2f4fbf5687f27e458a1a0fdd6062ea86df99101/docs_v2/Development/security/ssdlc-distilled.md
     Web:    https://docs.core.civitasconnect.digital/docs_v2/next/Development/security/ssdlc-distilled -->

---
sidebar_position: 3
title: Secure Development Guide
description: The security rules for every change to CIVITAS/CORE, for people and AI agents.
---

# Secure Development Guide

> Version 1.0, December 2026. Owner: the Security Architect ([Project roles](https://docs.core.civitasconnect.digital/docs_v2/next/Development/security/ssdlc#project-roles)).

The rules for every change to CIVITAS/CORE, for project members, external contributors and AI agents. The [SSDLC policy](https://docs.core.civitasconnect.digital/docs_v2/next/Development/security/ssdlc) describes the process around them (roles, gates, releases); operators find their tasks in [Security Hardening](https://docs.core.civitasconnect.digital/docs_v2/next/Deployment/security-hardening).

Each bullet is a rule. If you cannot follow one, name it in the merge request (MR) and say why; the reviewer decides or asks the Security Architect.

## Guidelines per area

| Area | Also follow |
| --- | --- |
| AI-assisted work | [AI Usage Policy](./ai-usage-policy-purpose-and-responsibility.md) |
| Tickets and design | [Security Architecture Principles](./security-architecture-principles.md), [Security Properties](./security-properties.md) |
| Backend (Java) | [Java Style Guide](./backend-style-guide.md) |
| Frontend | [Frontend Style Guide](./frontend-style-guide.md) |
| Helm charts, Helmfile, images | [Deployment Requirements](https://docs.core.civitasconnect.digital/docs_v2/next/Development/devops/deployment/deployment-requirements), [Container Image Guidelines](./container-image-guidelines.md) |
| New open source component | [Open Source Standards](https://docs.core.civitasconnect.digital/docs_v2/next/Architecture/platform-architecture/open-source-standards) |
| Review | [Code Review](https://docs.core.civitasconnect.digital/docs_v2/next/Development/code-review#security-review) |

## What CI does for you

- **civitas-core-platform**: SAST, Secret Detection and Dependency Scanning run in every pipeline; they report and do not fail it. Trivy fails the image job on a fixable Critical finding, and the image gets no version or branch tag. Syft writes an SBOM per image.
- **civitas-core-deployment**: pre-commit hooks, `helm lint`, Kyverno policy tests and a Kyverno scan of the rendered manifests (reports only). No secret detection yet ([deployment#446](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-deployment/-/work_items/446)).
- **Nightly**: Renovate opens the dependency updates; scan boards check `develop` and the last release.

You need not run the scanners locally, build SBOMs or keep dependency lists. Not in place yet: image signing ([platform#1697](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/work_items/1697)) and secret scanning of images ([platform#2861](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/work_items/2861)).

In civitas-core-platform, findings do not fail the pipeline, but approvals stop the merge: see [Quality Gates](https://docs.core.civitasconnect.digital/docs_v2/next/Development/security/ssdlc#quality-gates).

## Working with the MR checklists

- Fill in every section of the repository's MR template that applies. Tick a box only if you did what it says.
- Link the issue so that GitLab closes it on merge (`Closes #123`).
- For AI-assisted work, state the AI maturity ([AI Usage Policy](./ai-usage-policy-purpose-and-responsibility.md)).

## Rules for every change

### Keep defaults secure

- A new feature flag or configuration option defaults to the safest setting: least privilege, minimal exposure. Document the default and why it is safe.
- Authentication and authorization deny by default: a request that no rule allows is rejected ([SP-AUTHZ-1](./security-properties.md#sp-authz-1)).
- Keep every agreed [security property](./security-properties.md). If your change would alter one, ask the Security Architect first.

### Interfaces

- Authenticate the caller and validate the input at the first entry point of every externally reachable interface.
- Encode or sanitise content that goes into HTML or into a shell or system call.
- Show no versions or component names to unauthenticated users, and no internal components to non-administrators.
- Put no sensitive data into URLs; use a header or the request body.

### Dependencies

- Renovate updates existing dependencies ([renovate-config](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/renovate-config)). These rules are for adding one.
- Add a dependency only if its value outweighs its risk. For less than about 50 lines of code, write the code yourself.
- Pin it in the lockfile; pin base images by digest.
- Give the rationale (why this library, why secure enough) and the risk assessment in the MR template. For a high-risk or widely used component, rate the risk with the scheme in the [Open Source Standards](https://docs.core.civitasconnect.digital/docs_v2/next/Architecture/platform-architecture/open-source-standards); the reviewer comments on the rating.
- Ship only what runs: no debugging tools, no unused dependencies.

### Secrets

- Never commit secrets, keys or tokens.
- If you did: revoke or rotate the secret first, then remove it, and tell the Security Architect. Rewriting the history alone does not help.
- Read secrets from environment variables or mounted files, filled from Kubernetes Secrets at runtime.

### Cryptography

- Use the standard library of your language or an established library. Never implement an algorithm yourself.
- Algorithms and key lengths comply with [BSI TR-02102](https://www.bsi.bund.de/DE/Themen/Unternehmen-und-Organisationen/Standards-und-Zertifizierung/Technische-Richtlinien/TR-nach-Thema-sortiert/tr02102/tr02102_node.html): part 1 for algorithms, part 2 for TLS. The common cases:
  - AES with 128-bit keys or longer, in GCM mode.
  - SHA-256 or longer (SHA-2, SHA-3). Never MD5 or SHA-1.
  - RSA with 3000-bit keys or longer (3072 in practice); OAEP padding for encryption.
  - Elliptic curves of 250 bit or more, for example P-256 or brainpoolP256r1.
  - TLS 1.3, or TLS 1.2 with a cipher suite from TR-02102-2.
- For anything else, check TR-02102-1 and cite it in the MR.
- Inside the cluster, Linkerd encrypts traffic between components with mTLS; you need no TLS of your own there.

### Error handling and logging

- Do not log personal data; where you must for debugging, mask it with `*`. Never log passwords, tokens or other secrets.
- Put debug output such as stack traces behind a switch that is off by default.
- Include a correlation or trace ID.
- Users get generic error messages; details go to the server log.

```java
// ❌ Exposes internal errors
catch (SQLException e) {
  return ResponseEntity.status(500).body(e.getMessage());
}

// ✅ Generic error for the user, details in the log
catch (SQLException e) {
  logger.error("Database error, request {}", requestId, e);
  return ResponseEntity.status(500).body("Internal server error");
}
```

### Testing

- Test authorization decisions, allowed and denied; for OPA policies with policy tests.
- Test error paths and input validation.
- For a non-trivial change, test its security-relevant scenario.

### Vulnerability management

- Fix the new findings that your change brings.
- A finding you do not fix is dismissed in GitLab with a reason (false positive, mitigating control or acceptable risk) and a comment a reviewer can check, for example "not reachable because …".
- Accepting the risk of a High or Critical finding needs the PO's approval, noted in the dismissal comment ([platform#1473](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/work_items/1473)).
- External contributors cannot dismiss findings: name the finding and your reasoning in the MR, and a maintainer takes over.
- A fix MR or ticket from the Security Architect: drop a Low one if you must; tell the Security Architect before you drop a Medium one; drop a High or higher one only after a discussion, with an alternative.
- Never describe an open vulnerability in a public issue, MR or chat; see [Reporting Vulnerabilities](https://docs.core.civitasconnect.digital/docs_v2/next/Development/security/reporting-vulnerabilities).

## When to involve security

Before you write code, label the ticket `cop it-sec` and ask the Security Architect in it, if you:

- change authentication, authorization, cryptography or secret handling;
- add an external integration, a plugin mechanism or a cross-instance feature;
- are unsure about data classification or tenant isolation;
- would change an agreed security property;
- want to accept security debt on purpose.

A short summary is enough. External contributors without label rights name the area in the issue; a maintainer adds the label.

## Further references

- [SSDLC policy](https://docs.core.civitasconnect.digital/docs_v2/next/Development/security/ssdlc), with [where the security content lives](https://docs.core.civitasconnect.digital/docs_v2/next/Development/security/ssdlc#where-the-security-content-lives).
- [TR-03187 Conformance Statement](https://docs.core.civitasconnect.digital/docs_v2/next/Architecture/platform-architecture/tr-conformance-statement): status per requirement.
- [Threat Landscape](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/wikis/home/Information-Security/Threat-Landscape): who might attack the platform.
