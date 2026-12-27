# Working on this repository

## Names shared with the workflow files

No test runs `main` or the workflow files, so they are reviewed side by side. The commands, the environment variables, the step outputs and the files that jobs hand over to each other MUST be named in `Main.kt`, and nowhere else in `src/main`.

The job classes MUST take these values and files as arguments, and return what `main` has to output.
