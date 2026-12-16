# Backend SDD Architect — Claude Code and Antigravity

This skill contains reusable instructions for producing backend System Design Documents (SDDs), architecture decisions, database/API specifications, Mermaid diagrams, implementation plans, and design reviews.

It is documentation-first: do not implement application code during the SDD phase.

## Google Antigravity installation

Copy the complete `backend-sdd-architect` folder into your workspace:

```text
your-project/
└── .agent/
    └── skills/
        └── backend-sdd-architect/
            └── SKILL.md
```

Antigravity can discover workspace skills from `.agent/skills/`. You can then ask the agent to use the `backend-sdd-architect` skill when preparing or reviewing an SDD.

For a user-wide installation, use Antigravity's supported global skills location if available in your installed version; otherwise use the workspace location above.

## Claude Code installation

Copy the complete folder into:

```text
your-project/
└── .claude/
    └── skills/
        └── backend-sdd-architect/
            └── SKILL.md
```

Or install globally under:

```text
~/.claude/skills/backend-sdd-architect/
```

Invoke in Claude Code with:

```text
/backend-sdd-architect
```

## Scope

The skill guides requirement analysis, architecture decisions, documentation generation, Mermaid diagrams, and self-review. It does not implement application code during the design phase.
