---
name: shroud-next-task
description: Runs the next task of the Shroud execution plan from a clean context. It orients from the brain handoff, loads only what the task needs, implements, verifies, records in the brain, commits, and stops. At the end of a phase it asks the user to /clear. Use when the user says "next task", "continue", "start phase N", or invokes /shroud-next-task.
---

# Next Shroud task

Source of truth: `docs/EXECUTION_PLAN.md`. Memory: `.claude/brain/`.

## 1. Orient (keep context small)

1. Read `.claude/brain/HANDOFF.md`. If the user named a task, use that one; otherwise use the handoff's "Next task". Confirm it is the first `TODO` in its phase with all dependencies `DONE`.
2. Read `.claude/brain/INDEX.md` and the current phase journal. For earlier phases read only their "Phase summary" blocks.
3. Read the task's section in `docs/EXECUTION_PLAN.md` and the `docs/ARCHITECTURE.md` sections it lists. Don't read the whole architecture doc.
4. Load `shroud-architecture` plus the skills the task lists. For agent/LLM work, load `claude-api` before writing code.
5. Run `git status` and `git log --oneline -5`.
6. If the task needs something from the user (accounts, tokens, product decisions in `docs/OPEN_QUESTIONS.md`), ask first.

## 2. Implement

- Stay inside the task's scope. Write later work into the journal's follow-ups with the task ID.
- Mark the task `IN PROGRESS` in `EXECUTION_PLAN.md`.
- Never put secrets in code, the repo or the APK. Tokens and keys are entered at runtime in dev-only screens.

## 3. Verify

Run what applies and check the task's acceptance criteria one by one:

```bash
./gradlew :app:assembleDebug        # :app:assembleRelease alone when R8/release matters (~3 min)
./gradlew :app:installDebug
adb shell am start -n <applicationId>/.MainActivity
adb exec-out screencap -p > <scratchpad>/screen.png
adb shell uiautomator dump /sdcard/ui.xml && adb pull /sdcard/ui.xml <scratchpad>/
```

Look at the screenshots yourself. State clearly what could not be verified (for example iOS without Xcode).

## 4. Record

1. Append the task entry to the phase journal (template inside the journal).
2. Add decisions with reasons and rejected alternatives to `brain/decisions.md`. Resolved questions move out of `docs/OPEN_QUESTIONS.md`.
3. Create or update topic notes in `brain/topics/` and list new ones in `INDEX.md`.
4. If a pattern was applied for the second time and will repeat, promote it into `.claude/skills/<name>/SKILL.md`.
5. Mark the task `DONE` in `EXECUTION_PLAN.md`.
6. Overwrite `brain/HANDOFF.md` (current phase, last finished task, next task, blockers, uncommitted work, notes).

## 5. Finish

1. Stage only the task's files (`git status`, `git diff --cached --stat`) and commit with a short imperative subject.
2. **If this was the last task of the phase:**
   - Write the journal's "Phase summary" block.
   - Set the phase `DONE` in the Progress table.
   - Point `HANDOFF.md` at the next phase's first task, then commit.
   - Tell the user: "Phase N is done. Please run `/clear`, then `/shroud-next-task` to start phase N+1."
   - Stop. Do not start the next phase in this context.
3. Otherwise report what changed, how it was verified, what the user needs to do, and the next task. Then stop. Suggest `/clear` if the context is large.
