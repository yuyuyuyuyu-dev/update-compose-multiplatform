# update-compose-multiplatform

A reusable workflow that keeps the version catalog of a Compose Multiplatform project up to date, together with the libraries that have to match Compose Multiplatform and the JS and Wasm lock files.

## Table of contents

- [Why it was built](#why-it-was-built)
- [What it does](#what-it-does)
- [How to use](#how-to-use)
- [License](#license)

## Why it was built

I was maintaining my Compose Multiplatform apps with Dependabot and Renovate, and learned that they do not fit such a project. The libraries around Compose Multiplatform have to be chosen to match Compose Multiplatform itself, not bumped to their latest versions. A new Kotlin breaks the build until the JS lock file is updated, and a new Compose Multiplatform does the same to the JS and Wasm lock files when the project uses npm. Only Kotlin and Compose Multiplatform need the lock files updated, but Dependabot and Renovate do not update them, so Kotlin has to be left to this workflow too. Rather than asking you to keep several libraries away from those tools, this workflow takes care of the whole version catalog.

## What it does

On each run, it reads `gradle/libs.versions.toml` of each project in your default branch and:

- Moves Compose Multiplatform to the latest stable release in [its CHANGELOG](https://github.com/JetBrains/compose-multiplatform/blob/master/CHANGELOG.md), and the libraries that the CHANGELOG pairs with it to the versions listed for that release.
- Moves every other library and plugin to its latest version in Maven Central, the Google Maven repository or the Gradle Plugin Portal.
- Keeps a stable version on stable versions. A prerelease moves to a later prerelease of the same version, or to a stable version. The dependencies you list in `dependencies-allowing-prereleases` move to their latest version, even if it is a prerelease.
- Updates the lock files that the project has on every run, whether or not a dependency was updated: `kotlin-js-store/yarn.lock`, `kotlin-js-store/wasm/yarn.lock`, `kotlin-js-store/package-lock.json` and `kotlin-js-store/wasm/package-lock.json`.
- Opens a pull request with the changes, and links each new version to its GitHub release when one is found. While the pull request is open, later runs update it instead of opening another. With auto-merge turned on, the updates that may merge automatically go to a second pull request that has auto-merge enabled.

## How to use

### Prerequisites

- A GitHub App that has read and write access to the contents and the pull requests of your repository, and is installed on your repository. The workflow opens the pull requests as this app.
- The client ID of the app, saved as a variable in your repository.
- A private key of the app, saved as a secret in your repository.

If you already have such an app, for example to enable auto-merge on Renovate pull requests, you can use it here too. To set these up, follow [Authenticating with a GitHub App](https://docs.github.com/en/apps/creating-github-apps/authenticating-with-a-github-app/making-authenticated-api-requests-with-a-github-app-in-a-github-actions-workflow#authenticating-with-a-github-app) in the GitHub documentation.

The workflow runs `./gradlew` of your project to update the lock files in a job that can only read your repository. The job that holds the token of the app runs none of your build, and takes nothing from that job but the lock files.

Stop Dependabot or Renovate from updating the version catalog, so that they do not open pull requests that compete with this workflow.

### Installation

Add the following file to your repository as `.github/workflows/update-compose-multiplatform.yml`:

```yaml
name: Update Compose Multiplatform
on:
  schedule:
    - cron: "<minute> <hour> * * *"
  workflow_dispatch:
permissions: {}
jobs:
  update-compose-multiplatform:
    permissions:
      contents: read
    uses: yuyuyuyuyu-dev/update-compose-multiplatform/.github/workflows/update-compose-multiplatform.yml@<version>
    with:
      app-client-id: ${{ vars.<PULL_REQUEST_APP_CLIENT_ID> }}
    secrets:
      app-private-key: ${{ secrets.<PULL_REQUEST_APP_PRIVATE_KEY> }}
```

In the file, replace:

- `<minute>` and `<hour>` with a time in UTC that you pick at random, not at the top of the hour. When many repositories run at the same time, Maven Central refuses their requests, and the run can fail.
- `<version>` with the version of this workflow to use, such as `v1`.
- `<PULL_REQUEST_APP_CLIENT_ID>` and `<PULL_REQUEST_APP_PRIVATE_KEY>` with the names of your variable and your secret.

The `contents: read` permission lets the job that updates the lock files check out your repository.

The file runs the workflow once a day. To run it on another schedule, see how to write the schedule in [the GitHub Actions documentation](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows#schedule).

### Options

To enable auto-merge, update projects that are not at the root of your repository, try prereleases of some dependencies, or run Gradle on another JDK, add inputs under `with` in the file. With every option turned on, that part of the file becomes:

```yaml
with:
  app-client-id: ${{ vars.<PULL_REQUEST_APP_CLIENT_ID> }}
  auto-merge: squash
  auto-merge-update-types: minor,patch
  project-directories-to-update: |
    .
    example
  dependencies-allowing-prereleases: |
    io.ktor:ktor-client-core
    dev.yuyuyuyuyu.composepwa
  jdk-distribution: temurin
  jdk-version: "17"
```

### Inputs

| Name                                | Default   | Description                                                                                                                                                                                                                                                                               |
| ----------------------------------- | --------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `app-client-id`                     |           | Required. The client ID of the GitHub App that opens the pull requests.                                                                                                                                                                                                                   |
| `auto-merge`                        | `disable` | The merge method to enable auto-merge with: `squash`, `merge` or `rebase`. `disable` leaves auto-merge off and puts every update in one pull request.                                                                                                                                     |
| `auto-merge-update-types`           |           | The update types to enable auto-merge for, separated by commas: `major`, `minor` and `patch`. Required unless `auto-merge` is `disable`.                                                                                                                                                  |
| `project-directories-to-update`     | `.`       | The directories of the Compose Multiplatform projects to keep up to date, one on each line, relative to the root of your repository. Set it when a project is not at the root, or when your repository has more than one. The updates of all the projects go into the same pull requests. |
| `dependencies-allowing-prereleases` |           | Optional. The dependencies to move to their latest version even if it is a prerelease, one on each line: the `group:name` of a library or the ID of a plugin.                                                                                                                             |
| `jdk-distribution`                  | `zulu`    | The JDK distribution to run Gradle on, as [actions/setup-java](https://github.com/actions/setup-java) names it. The default matches the Compose Multiplatform project wizard.                                                                                                             |
| `jdk-version`                       | `21`      | The JDK version to run Gradle on. It must be 17 or later, because the workflow runs its own tool on it too.                                                                                                                                                                               |

### Secrets

| Name              | Description                                                               |
| ----------------- | ------------------------------------------------------------------------- |
| `app-private-key` | Required. The private key of the GitHub App that opens the pull requests. |

## License

[MIT](LICENSE)
