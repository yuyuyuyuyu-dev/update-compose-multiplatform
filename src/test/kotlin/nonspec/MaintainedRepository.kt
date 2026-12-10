package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeRepository
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.GitEntry
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.git

class MaintainedRepository private constructor() : FakeRepository() {
    fun squashMerge(
        branch: String,
        message: String,
    ) {
        git(directory = staging, "fetch", "--quiet", "origin", "refs/heads/$branch")
        git(directory = staging, "merge", "--quiet", "--squash", "FETCH_HEAD")
        commit(message = message)
    }

    fun amendCommit(
        branch: String,
        vararg entries: GitEntry,
    ) {
        git(directory = staging, "fetch", "--quiet", "origin", "refs/heads/$branch")
        git(directory = staging, "checkout", "--quiet", "--detach", "FETCH_HEAD")
        add(*entries)
        git(
            directory = staging,
            "-c",
            "user.name=Octocat",
            "-c",
            "user.email=octocat@example.com",
            "commit",
            "--quiet",
            "--amend",
            "--no-edit",
        )
        git(directory = staging, "push", "--quiet", "--force", "origin", "HEAD:refs/heads/$branch")
        git(directory = staging, "checkout", "--quiet", "main")
    }

    companion object {
        fun initBare(): MaintainedRepository =
            MaintainedRepository()
                .apply {
                    git(directory = root, "init", "--quiet", "--bare", "--initial-branch=main", origin.path)
                    git(directory = root, "init", "--quiet", "--initial-branch=main", staging.path)
                    git(directory = staging, "remote", "add", "origin", origin.path)
                }
    }
}
