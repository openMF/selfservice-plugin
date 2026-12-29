# Contributing to the Self Service Plugin

Thank you for your interest in contributing! This guide will get you set up and pointed to the right resources.

---

## Development Setup

### Prerequisites

| Requirement | Version |
|---|---|
| Java (JDK) | **25** |
| Maven | 3.6+ (or use the included `./mvnw` wrapper) |
| Docker | Required for integration tests ([Testcontainers](https://www.testcontainers.org/)) |
| Apache Fineract build used by Maven | `fineract.version` in [pom.xml](pom.xml) |
| Apache Fineract image used by integration tests | `fineract.it.image` in [pom.xml](pom.xml) |

The Maven build resolves the Fineract artifacts specified by `fineract.version`.
Integration tests use the image specified by `fineract.it.image`. The plugin version
`1.16.0-SNAPSHOT` is separate from the Fineract build version.
Maven downloads the Fineract dependencies during the build, and Testcontainers starts the
Fineract image during integration tests.

### Build

```bash
git clone https://github.com/openMF/selfservice-plugin.git
cd selfservice-plugin
./mvnw clean package -Dmaven.test.skip=true
```

### Add as a Maven/Gradle Dependency

If you're building a project that depends on this plugin:

**Repository:** `https://mifos.jfrog.io/artifactory/libs-snapshot-local/`

**Maven:**
```xml
<dependency>
    <groupId>community.mifos</groupId>
    <artifactId>selfservice-plugin</artifactId>
    <version>1.16.0-SNAPSHOT</version>
</dependency>
```

**Gradle:**
```groovy
implementation 'community.mifos:selfservice-plugin:1.16.0-SNAPSHOT'
```

---

## Testing

The project has a multi-tier test pyramid (unit → integration) with JaCoCo coverage enforcement.

For the full guide — including how to run tests, add new integration tests, naming conventions, and CI structure — see **[TESTING.md](TESTING.md)**.

Quick start:

```bash
# Unit tests only (~60s, no Docker)
./mvnw clean test

# Full pipeline including integration tests (Docker required)
./mvnw clean verify
```

---

## Code Style

The project uses [Google Java Format](https://github.com/google/google-java-format) enforced by the [Spotless](https://github.com/diffplug/spotless) Maven plugin. Non-conforming code will fail the build.

```bash
# Auto-fix formatting before committing
./mvnw spotless:apply
```

For more on coding standards, common patterns, and API design conventions, see **[AGENTS.md](AGENTS.md)**.

---

## Video Evidence

This plugin is the backend of the reference app,
[openMF/mobile-banking](https://github.com/openMF/mobile-banking), so a change must not break anything else.
**Every pull request that changes the plugin needs a video. Without it, the pull request is not merged.**

The video shows a Fineract server that runs the plugin built from your branch, and on it:

1. **The change.** Show the requests and their answers (terminal, Swagger or an API client), or the app if people can see
   the change there. For a fix, also show the problem before it.
2. **That the rest still works.** Use the reference app with that server and go through the main flows: sign in, accounts
   and movements, a transfer, beneficiaries, and sign out. If you changed the registration, the PIN, the authenticator or
   the notifications, show those flows too.

How to add it:

- Drag the file into the description of the pull request and write in one line what each video shows. Several short videos
  are fine.
- Record on your own test server with made-up data. The video is public: no real names, IDs, faces or phone numbers, and
  no passwords, tokens or keys of a server that other people use.

The tests are still required: the video does not replace them. Only a change that cannot affect the plugin, such as
documentation, needs no video. Say so in the description.

---

## How to Contribute

1. **Fork** the repository and create a feature branch from `develop`.
2. **Write tests** — new features must include test coverage. See [TESTING.md](TESTING.md) for conventions.
3. **Follow the code style** — run `./mvnw spotless:apply` before committing.
4. **Record the video** that shows your change and that the main flows still work. See [Video Evidence](#video-evidence).
5. **Open a Pull Request** against `develop` with a clear description of your changes and the video.

You can also contribute by:
- Reviewing PRs from other contributors
- Helping triage and respond to issues
- Improving documentation

Active contributors are promoted to committer status on this project.

We recommend that you **Watch** and **Star** this project on GitHub to stay up to date.
