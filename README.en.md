# Developer Guide

[繁體中文](README.md) | **English**

Before starting implementation, every developer on this project should read the team guidelines, the system architecture, and the development specification of their own team.

## 1. Team Collaboration Guidelines

- [CONTRIBUTING.en.md](./CONTRIBUTING.en.md) — Git branches, Pull Requests, Code Review, testing, and cross-team collaboration rules.

All developers must follow this document.

## 2. System Architecture and Technology Stack

- [System Architecture](./docs/architecture/System_Architecture.en.md) — System architecture, how the five teams' modules relate, and the Android / Three.js integration.
- [Technology Stack](./docs/architecture/Technology_Stack.en.md) — Programming languages, frameworks, dependencies, and version rules.
- [Development Environment Setup and Build Guide](./docs/Environment_Setup.en.md) — JDK and Android SDK setup on Linux, macOS, and Windows, plus Gradle builds and dependency updates.

Develop according to the unified technology stack, and do not change shared dependencies in ways that affect other teams.

## 3. Team Development Specifications

Read the development specification of your own team:

| Team | Development specification | V0.1 schedule |
|---|---|---|
| Map Team | [Map Team](./docs/development/Map_Team_Development.en.md) | [Map Team schedule](./docs/planning/v0.1/milestones/map-team.en.md) |
| Localization Team | [Localization Team](./docs/development/Localization_Team_Development.en.md) | [Localization Team schedule](./docs/planning/v0.1/milestones/localization-team.en.md) |
| Route Team | [Route Team](./docs/development/Route_Team_Development.en.md) | [Route Team schedule](./docs/planning/v0.1/milestones/route-team.en.md) |
| 3D Team | [3D Team](./docs/development/3D_Team_Development.en.md) | [3D Team schedule](./docs/planning/v0.1/milestones/3d-team.en.md) |
| UI Team | [UI Team](./docs/development/UI_Team_Development.en.md) | [UI Team schedule](./docs/planning/v0.1/milestones/ui-team.en.md) |

Each team may decide its own internal implementation, but it must comply with its development specification and the cross-team interface contracts.

## 4. Shared Cross-team Specifications

When your work involves another team's data or functions, you must refer to:

- [Data Specification](./docs/interfaces/schemas/Data_Specification.en.md) — The eight unified data formats.
- [Function Interface](./docs/interfaces/functions/function.en.md) — Input, output, and usage conditions of cross-team Functions.

No single team may change a cross-team interface on its own.

## 5. Development Workflow

1. Read the team guidelines and technology stack of this project.
2. Read the development specification of your own team.
3. Identify the cross-team data and Functions you need to use.
4. Implement on a development branch.
5. Run basic tests when the feature is complete.
6. Open a Pull Request to `master`.
7. Merge only after the required checks pass and at least one reviewer who is not the author approves.

Changes to the unified data specification, cross-team Functions, or the technology stack must first be coordinated with the affected teams.

> The Chinese documents are authoritative; the `.en.md` files are translations.

## 6. Layered 1F Map and Offline Draft Checks

The 1F SVG contains classified layers, closed wall outlines, separate doors and editable labels, plus a matching navigation draft.
It covers 41 rooms, 7 entrances and 6 candidate stair/elevator access points with 157 nodes and 159 edges. Physical measurements are deferred by the user; distances remain in SVG units. Facility access and cross-floor shaft matching remain unconfirmed; no cross-floor edges are included.

- [SVG structure notes](data/svg/README.md)
- [Draft data, rebuilding and open questions](data/drafts/floor-1/README.md)
- [Draft consistency and formal delivery report](data/drafts/floor-1/validation-report.json)

For offline preview, run `python -m http.server 8080 --bind 127.0.0.1` from the repository root and open
<http://127.0.0.1:8080/examples/floor1-graph-draft.html>.
The tools use Python / Node built-ins and an isolated preview A*. They add no npm packages and do not implement the Android route team's API.
Passing draft checks does not establish measured world coordinates or complete APK acceptance.

## 7. Layered 2F Map and Navigation Draft

The 2F vector plan now has a layered SVG and a matching draft with 30 rooms, 3 exterior doors and 5 candidate facility access points: 116 nodes and 119 edges. Metric calibration, the shared building origin and cross-floor facility matching remain pending; no cross-floor edges are included.

- [2F data, rebuilding commands and limitations](data/drafts/floor-2/README.md)
- [2F validation report](data/drafts/floor-2/validation-report.json)
- After starting the offline server, open `examples/floor2-graph-draft.html`.

## 8. Layered 3F Map and Navigation Draft

The 3F drawing (29-4) now has a layered SVG and a matching draft with 119 nodes and 121 edges. A306-1 temporarily shares A306's node; A302 remains visible but has no confirmed connection to the graph. Access to A304 through the machine-room vestibule and facility access points require site review. World coordinates and cross-floor connections remain pending.

- [3F data, rebuilding commands and limitations](data/drafts/floor-3/README.md)
- [3F validation report](data/drafts/floor-3/validation-report.json)
- After starting the offline server, open `examples/floor3-graph-draft.html`.

## 9. Shared Building Origin and Alignment Control

All floors use batch `2026-12-02-eng5-origin-draft2`. Following merged PR #15, the official origin is the top-left corner of the 1F SVG viewBox (O); the A129 wall corner is retained only as alignment control R. Metric scale and upper-floor heights remain pending. See the [coordinate registration notes](docs/maps/eng5-coordinate-reference.md).
