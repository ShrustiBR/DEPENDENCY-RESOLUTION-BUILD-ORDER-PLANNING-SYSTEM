# Dependency Resolution & Build Order Planning System

A desktop application built with **Java Swing** (no external libraries) that takes a set of software modules and their dependencies, works out a valid build order, finds the critical path, and shows how much time parallel builds can save.

It also answers a practical question: *"If I change this module, what has to be rebuilt?"*

---

## Features

- **Dependency graph editor**: add, update and delete modules with a build time and a list of dependencies.
- **Build order generation** using two swappable algorithms:
  - Kahn's algorithm (BFS, in-degree based)
  - DFS post-order
- **Parallel build levels**: modules that can be built at the same time are grouped together.
- **Critical path detection**: the longest chain of dependent modules, which sets the minimum possible build time.
- **Sequential vs parallel comparison**: total time, time saved, and speed-up factor.
- **Gantt-style schedule** for a chosen number of workers, with bars that adjust as you change the worker count.
- **Change impact analysis**: select a module to see every module affected, how many steps away each one is, and the rebuild time.
- **Interactive graph view**: click, hover, drag nodes, zoom with the mouse wheel, drag the background to pan, and use arrow keys to walk through the build order.
- **Error detection with clear messages**:
  - Circular dependencies (reports the exact cycle)
  - Missing dependencies
  - Duplicate modules (case-insensitive)
  - Invalid build times or empty names
  - A module depending on itself
- **Import / export** modules as CSV, plus a built-in sample project.
- **Reduced motion mode** for people who prefer no animation.

---

## Requirements

- **Java JDK 15 or higher** (the code uses text blocks, `"""`)

Check your version:

```bash
java -version
```

---

## How to Run

```bash
javac Main.java
java Main
```

Everything is in a single file, `Main.java`.

To turn off animations:

```bash
java -DreduceMotion=true Main
```

You can also set the environment variable `REDUCE_MOTION=1`.

---

## How to Use

1. Launch the app and click **Sample** to load an example project, or add your own modules.
2. For each module, enter:
   - **Name**
   - **Build time** (a positive whole number, in seconds)
   - **Dependencies** (comma-separated names of modules it needs)
3. Switch between the three sheets:
   | Sheet | Shortcut | What it shows |
   |---|---|---|
   | Graph | Ctrl + 1 | Interactive dependency graph with the critical path in red |
   | Build order | Ctrl + 2 | Ordered build list, parallel levels and critical path |
   | Schedule | Ctrl + 3 | Sequential vs parallel timing and a Gantt chart for N workers |

   (On macOS, use Cmd instead of Ctrl.)
4. Click any module in the graph or the table to see its **change impact** in the notes panel.
5. Use **Open** and **Save** to load or store your project as a CSV file.

---

## CSV Format

```
# name,buildTime,dependencies
Utils,2,
Logger,1,Utils
Database,4,Config;Logger
```

- One module per line: `name,buildTime,dependencies`
- Separate multiple dependencies with a semicolon (`;`)
- Lines starting with `#` are comments

---

## Sample Project

The built-in sample models a small application:

```
Utils → Logger, Config → Database, Security → UserService, ProductService, PaymentService
→ OrderService → WebUI → Application
```

---

## How It Works

| Concept | Implementation |
|---|---|
| Graph storage | `Graph` holds modules in a `LinkedHashMap` and validates missing dependencies |
| Cycle detection | DFS with a recursion stack; returns the exact cycle path |
| Build order | `BuildOrderStrategy` interface with `KahnSorter` and `DfsSorter` (switchable at runtime) |
| Levels and critical path | `Plan` computes parallel levels, finish times and the longest path |
| Worker scheduling | `Schedule` uses list scheduling across a limited number of workers |
| Change impact | `ImpactResult` runs BFS over reverse dependencies |
| Service layer | `BuildPlannerService` acts as a facade between the UI and the algorithms |

### OOP concepts used

- **Encapsulation**: `Module` is immutable and normalizes its key
- **Abstraction**: `GraphAlgorithm` abstract class, `Validatable` interface
- **Polymorphism**: interchangeable sorting strategies
- **Inheritance**: custom exception hierarchy under `BuildPlannerException`
- **Exception handling**: `InvalidInputException`, `DuplicateModuleException`, `MissingDependencyException`, `CircularDependencyException`

---

## Project Structure

```
.
├── Main.java    # Entire application (model, algorithms, UI)
└── README.md
```

---
