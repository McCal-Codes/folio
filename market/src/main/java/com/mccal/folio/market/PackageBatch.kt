package com.mccal.folio.market

/**
 * Several changes applied as one: a package with the dependencies a [DependencyPlan] added, or a whole queue. Every
 * download is staged and checked before this runs ([PackageInstaller.stage]), so all that is left is applying.
 *
 * All or nothing. If one step fails, everything this batch already did is put back, newest first, with the same Undo a
 * single install has, and the step that failed is named. One Undo afterwards takes the whole batch back the same way.
 */
class PackageBatch(private val installer: PackageInstaller) {
    sealed interface Step {
        val name: String

        data class Install(val staged: PackageInstaller.Staged) : Step {
            override val name: String get() = staged.name
        }

        data class Remove(val id: String, override val name: String) : Step
    }

    /** One step that went through, kept so the batch can be taken back. */
    sealed interface Done {
        val name: String

        data class Installed(val result: InstallResult.Installed) : Done {
            override val name: String get() = result.installed.name
        }

        data class Removed(val removed: PackageInstaller.Removed) : Done {
            override val name: String get() = removed.record.name
        }
    }

    sealed interface Outcome {
        /** Every step went through. [done] is in the order applied; [undo] takes them back newest first. */
        data class Finished(val done: List<Done>) : Outcome {
            val installed: List<InstallResult.Installed> get() = done.filterIsInstance<Done.Installed>().map { it.result }
            val notes: List<String> get() = installed.flatMap { it.notes }
        }

        /**
         * [failed] did not go through, for [why], and the steps before it were put back. [notBack] names any of those
         * that could not come back exactly as they were: never skipped quietly.
         */
        data class RolledBack(val failed: String, val why: InstallResult, val notBack: List<String>) : Outcome
    }

    /**
     * Applies [steps] in order. [onStep] is told before each one, as "2 of 3", for the progress line. Removals are best
     * put first, so a package that replaces one being removed finds it gone.
     */
    fun run(steps: List<Step>, onStep: (index: Int, total: Int, name: String) -> Unit = { _, _, _ -> }): Outcome {
        // Written down before anything changes, step by step, so if Android ends the process part way the steps that
        // went through are taken back at the next start ([PackageInstaller.recoverInterruptedBatch]).
        if (!installer.batchBegin()) {
            val first = steps.firstOrNull()?.name.orEmpty()
            return Outcome.RolledBack(first, InstallResult.Failed(InstallResult.Reason.APPLY, "Folio couldn't write down what it was about to change"), emptyList())
        }
        val done = mutableListOf<Done>()
        try {
            for ((i, step) in steps.withIndex()) {
                onStep(i + 1, steps.size, step.name)
                val failure: InstallResult? = when (step) {
                    is Step.Install -> if (!installer.batchWillInstall(step.staged)) {
                        InstallResult.Failed(InstallResult.Reason.APPLY, "Folio couldn't write down ${step.name}")
                    } else {
                        when (val result = installer.applyStaged(step.staged)) {
                            is InstallResult.Installed -> { done += Done.Installed(result); null }
                            else -> result
                        }
                    }
                    is Step.Remove -> when (val removed = if (installer.batchWillRemove(step.id)) installer.removeKeeping(step.id) else null) {
                        null -> InstallResult.Failed(InstallResult.Reason.APPLY, "Folio couldn't remove ${step.name}")
                        else -> { done += Done.Removed(removed); null }
                    }
                }
                if (failure != null) return Outcome.RolledBack(step.name, failure, undo(done)).also { installer.batchEnd() }
            }
            return Outcome.Finished(done).also { installer.batchEnd() }
        } finally {
            // Ended above, or something threw part way: then the journal stays, and the next start takes the batch back.
            installer.batchAbandoned()
        }
    }

    /** Takes [done] back, newest first. Returns the names of any that could not come back as they were. */
    fun undo(done: List<Done>): List<String> = done.reversed().mapNotNull { step ->
        val back = runCatching {
            when (step) {
                is Done.Installed -> installer.undo(step.result)
                is Done.Removed -> installer.restoreRemoved(step.removed)
            }
        }.getOrDefault(false)
        step.name.takeUnless { back }
    }

    fun undo(outcome: Outcome.Finished): List<String> = undo(outcome.done)
}
