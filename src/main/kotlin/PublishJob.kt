package dev.yuyuyuyuyu.updatecomposemultiplatform

import kotlinx.serialization.json.Json

class PublishJob(
    private val runnerPaths: RunnerPaths,
    private val gitHubEndpoint: GitHubEndpoint,
    private val logDestination: Appendable,
) {
    private val workspace = Workspace(root = runnerPaths.workspace)

    fun run(
        appToken: String?,
        appSlug: String?,
    ): Result<Unit> =
        runningJob {
            check(!appToken.isNullOrEmpty() && !appSlug.isNullOrEmpty()) {
                "Pass the app-client-id input and the app-private-key secret, " +
                    "so that the workflow can create a token for the GitHub App."
            }
            val updates =
                Json.decodeFromString<VersionCatalogUpdates>(runnerPaths.temp.resolve(VERSION_CATALOG_UPDATES_FILE).readText())
            if (workspace.git("rev-parse", "HEAD") != updates.baseCommit) {
                logDestination.appendLine(
                    "::warning::The default branch moved during the run, so nothing is published. The next run updates it.",
                )
                return@runningJob
            }
            Publication(
                updates = updates,
                github = GitHub(endpoint = gitHubEndpoint, token = appToken, logDestination = logDestination),
                appSlug = appSlug,
                base = eventField(event = runnerPaths.event, "repository", "default_branch"),
            )
                .publish()
        }

    private inner class Publication(
        private val updates: VersionCatalogUpdates,
        private val github: GitHub,
        private val appSlug: String,
        private val base: String,
    ) {
        private val projects = updates.projectDirectories.map { Project(directoryAsPassed = it) }

        fun publish() {
            val lockFiles = handedOverLockFiles()
            val committerEmail = configureCommitter()
            updates.branches.forEach { update ->
                val pullRequest = github.openPullRequest(branch = update.name, base = base)
                if (pullRequest != null && pushedBySomeoneElse(branch = update.name, committerEmail = committerEmail)) {
                    logDestination.appendLine("Left ${pullRequest.url} as it is, because someone else pushed commits to it.")
                } else {
                    syncBranch(update = update, lockFileTexts = lockFiles[update.name].orEmpty(), pullRequest = pullRequest)
                }
            }
        }

        private fun handedOverLockFiles(): Map<String, Map<String, String>> {
            val branches = updates.branches.filter { it.updatesLockFiles }.map { it.name }
            if (branches.isEmpty()) {
                return emptyMap()
            }
            val lockFiles =
                Json.decodeFromString<Map<String, Map<String, String>>>(runnerPaths.temp.resolve(LOCK_FILES_FILE).readText())
            val paths = projects.flatMap { projectLockFiles(project = it, workspace = workspace).keys }.toSet()
            val expectedPaths = branches.associateWith { paths }
            val wrong = (expectedPaths.keys + lockFiles.keys).filter { lockFiles[it]?.keys != expectedPaths[it] }
            check(wrong.isEmpty()) {
                "The job that updates the lock files did not hand over just the lock files for ${listed(items = wrong)}."
            }
            return lockFiles
        }

        private fun syncBranch(
            update: BranchUpdate,
            lockFileTexts: Map<String, String>,
            pullRequest: PullRequest?,
        ) {
            if (!update.isPlanned) {
                closePullRequest(branch = update.name, pullRequest = pullRequest)
                return
            }
            workspace.git("checkout", "--quiet", "--force", "--detach", updates.baseCommit)
            (update.catalogs + lockFileTexts).forEach { (path, text) -> workspace.file(path = path).writeText(text) }
            val lockFiles =
                projects.mapNotNull { project ->
                    val tasks = projectLockFiles(project = project, workspace = workspace)
                    if (tasks.isEmpty()) {
                        null
                    } else {
                        LockFiles(
                            project = project,
                            command = lockFileCommand(lockFiles = tasks),
                            changed = changedFiles(paths = tasks.keys),
                        )
                    }
                }
            val changed = lockFiles.flatMap { it.changed }
            if (update.dependencies.isEmpty() && changed.isEmpty()) {
                closePullRequest(branch = update.name, pullRequest = pullRequest)
                return
            }
            val title = title(dependencies = update.dependencies)
            val body =
                body(
                    catalogs = projects.map { it.catalogPath },
                    dependencies = update.dependencies,
                    lockFiles = lockFiles,
                )
            workspace.git(arguments = listOf("add", "--") + update.catalogs.keys + changed)
            workspace.git("commit", "--quiet", "--message", title)
            pushBranch(branch = update.name)
            when {
                pullRequest == null -> {
                    val created = github.createPullRequest(branch = update.name, base = base, title = title, body = body)
                    update.autoMerge?.let { github.setAutoMerge(pullRequest = created, method = it) }
                    logDestination.appendLine("Opened ${created.url}.")
                }

                pullRequest.title != title || pullRequest.body != body -> {
                    github.editPullRequest(pullRequest = pullRequest, title = title, body = body)
                    if (update.autoMerge == null && pullRequest.autoMerge != null) {
                        github.setAutoMerge(pullRequest = pullRequest, method = null)
                    }
                    logDestination.appendLine("Updated ${pullRequest.url}.")
                }

                else -> {
                    logDestination.appendLine("${pullRequest.url} already has this update.")
                }
            }
        }

        private fun changedFiles(paths: Collection<String>): List<String> =
            workspace
                .git(arguments = listOf("diff", "--name-only", "-z", "--") + paths)
                .split("\u0000")
                .filter(String::isNotEmpty)

        private fun closePullRequest(
            branch: String,
            pullRequest: PullRequest?,
        ) {
            if (pullRequest != null) {
                github.comment(pullRequest = pullRequest, body = "Closing because $base needs none of these updates any more.")
                github.closePullRequest(pullRequest = pullRequest)
                logDestination.appendLine("Closed ${pullRequest.url}.")
            }
            if (workspace.git("ls-remote", "--heads", "origin", "refs/heads/$branch").isNotEmpty()) {
                workspace.git("push", "--quiet", "origin", "--delete", "refs/heads/$branch")
            }
        }

        private fun configureCommitter(): String {
            val (login, id) = github.user(appSlug = appSlug)
            val email = "$id+$login@users.noreply.github.com"
            workspace.git("config", "user.name", login)
            workspace.git("config", "user.email", email)
            return email
        }

        private fun pushedBySomeoneElse(
            branch: String,
            committerEmail: String,
        ): Boolean {
            workspace.git("fetch", "--quiet", "--depth=1", "origin", "refs/heads/$branch")
            return workspace.git("log", "-1", "--format=%ae%n%ce", "FETCH_HEAD").lines().any { it != committerEmail }
        }

        private fun pushBranch(branch: String) {
            val holdsTree =
                workspace.git("ls-remote", "--heads", "origin", "refs/heads/$branch").isNotEmpty() &&
                    workspace
                        .git("fetch", "--quiet", "--depth=1", "origin", "refs/heads/$branch")
                        .let {
                            workspace.git("rev-parse", "FETCH_HEAD^{tree}") == workspace.git("rev-parse", "HEAD^{tree}")
                        }
            if (holdsTree) {
                logDestination.appendLine("$branch already holds this update.")
            } else {
                workspace.git("push", "--quiet", "--force", "origin", "HEAD:refs/heads/$branch")
            }
        }
    }
}
