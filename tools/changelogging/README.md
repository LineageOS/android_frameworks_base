# Changelogging Tool

The `changelogging` tool is a code generation utility designed to automatically instrument Java source files to track and log changes to specific fields.

## Overview

The tool scans input Java files for classes annotated with `@TrackedType` and fields annotated with `@TrackedField`. For these annotated elements, it:
1.  **Injects Declarations**: Adds necessary helper fields (e.g., dirty bits, change logs) and methods (e.g., writers, loggers) to the classes.
2.  **Instruments Mutations**: Automatically wraps field assignments and modifications with code that updates the dirty bits and logs the changes.

This automation makes it easy to track and log state changes within complex object graphs, e.g. the WindowManager hierarchy.

## CLI Interface

The tool can be executed via command line with the following options:

```bash
changelogging [--classpath <paths>] --out-srcjar <output.srcjar> [--packages <pkg1,pkg2,...>] [--emit-companion-classes] [--noop] <input.srcjar>
changelogging [--classpath <paths>] --out-srcjar <output.srcjar> [--packages <pkg1,pkg2,...>] [--emit-companion-classes] [--noop] [<input.java>, ...]
```

### Arguments

*   `--classpath <paths>`: A list of paths (jars or directories) containing dependencies of the input files, separated by the system path separator (e.g., `:` on Linux/macOS, `;` on Windows). This is crucial for resolving types during analysis.
*   `--out-srcjar <output.srcjar>`: The path to the output `.srcjar` file where the transformed source files will be written. This argument is required.
*   `--packages <pkg1,pkg2,...>`: Optional comma-separated list of packages to instrument. When provided, only `.java` files whose `package ...;` declaration matches one of the specified packages (or any of their subpackages) will undergo AST analysis and transformation; all other `.java` files and non-Java files are copied directly to the output `.srcjar` without modification. As a safety guardrail, if any skipped `.java` file contains `@TrackedType` or `@TrackedField` annotations, the tool will abort with an error.
*   `--emit-companion-classes`: Optional flag. When provided, the tool generates companion classes for non-instrumentable types (e.g. android.graphics.Rect) and writes them to the output `.srcjar`. This flag should be enabled in exactly one module invocation (e.g. in `core/java/Android.bp`) to avoid duplicate class definitions.
*   `--noop`: Optional flag. If provided, the tool runs in "no-operation" mode, simply copying the input files to the output `.srcjar` without applying any transformations.
*   `<input.srcjar> | <input.java> ...`: The input files to process. This can be a single `.srcjar` file containing Java sources, or a list of individual `.java` files.

## Architecture

The following diagram illustrates the data flow and the main components of the tool:

```mermaid
graph TD
    SourceFiles(Source Files) --> AnnotationFinder[AnnotationFinder]
    AnnotationFinder --> Annotations(Tracked Fields & Types)
    Annotations --> DeclarationsInjector[DeclarationsInjector]
    Annotations --> MutationInstrumentor[MutationInstrumentor]
    DeclarationsInjector --> CodeChanges(Code Changes)
    MutationInstrumentor --> CodeChanges
    CodeChanges --> CodeTransformer[CodeTransformer]
    SourceFiles --> CodeTransformer
    CodeTransformer --> TransformedFiles(Transformed Source Files)

    %% Paint data nodes light grey
    style SourceFiles fill:#eaeaea,stroke:#a0a0a0
    style Annotations fill:#eaeaea,stroke:#a0a0a0
    style CodeChanges fill:#eaeaea,stroke:#a0a0a0
    style TransformedFiles fill:#eaeaea,stroke:#a0a0a0
```

### Component Details

*   **AnnotationFinder**: Parses the AST of input files to identify `@TrackedType` and `@TrackedField` annotations, producing metadata about what needs to be tracked.
*   **DeclarationsInjector**: Generates code changes to inject tracking infrastructure into classes: a bitset to track dirty fields (one bit per field) and helper methods.
*   **MutationInstrumentor**: Analyzes code for assignments or modifications to tracked fields and generates code changes to wrap these operations with tracking logic.
*   **CompanionClassGenerator**: Generates companion classes (`ChangeLog_*`) and dirty tracking sets (`ChangeLog_DirtySet`) for non-instrumentable types (such as `android.graphics.Rect`, `Point`, and `Insets`) when `--emit-companion-classes` is enabled.
*   **CodeTransformer**: Applies the collection of generated `CodeChanges` to the original source code, ensuring original line numbers are preserved.
