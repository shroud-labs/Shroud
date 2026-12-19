# Phase 0: Spikes

**Goal:** Go/no-go on the riskiest assumptions before writing product code.

**Status:** IN PROGRESS

## Tasks
- [x] S1 Play policy check
- [ ] S2 Interpreter prototype
- [ ] S3 Git + PR on device
- [ ] S4 Compiled preview feasibility (dev flavor)

## Journal

Append one entry per finished task:

```
### <ID> <title> (<date>)
- Done: what was built or learned (2–5 bullets)
- Files/modules: main paths touched
- Verified: commands/devices used; what could not be verified
- Gotchas: surprises worth remembering
- Follow-ups: work deferred to later tasks (with task ID)
```

### S1 Play policy check (2026-12-19)
- Done: read the current Device and Network Abuse and Malware policies and saved verbatim quotes with links. The interpreter exception ("code that runs in a virtual machine or an interpreter where either provides indirect access to Android APIs") covers a whitelist interpreter. Compiled dex preview stays dev-only. Drafted the question to Play support.
- Files/modules: `.claude/brain/topics/play-policy.md`, `decisions.md`, `docs/OPEN_QUESTIONS.md` (Q9).
- Verified: policy pages fetched on 2026-12-19. Neither page shows a last-updated date. Play support has not answered (the question is not sent yet).
- Gotchas: the policy says nothing about AI-generated code. The interpreted-languages clause makes Shroud responsible for anything interpreted code can do, so the interpreter must have no reflection, JNI or direct Android API access.
- Follow-ups: E4 enforces the interpreter constraints in `play-policy.md`. B4 adds an APK check that the `play` flavor has no DexClassLoader/kotlinc/D8 and re-reads the policy. The user sends the Play support question (Q9).

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome:
- What the next phase inherits:
- Open risks:
