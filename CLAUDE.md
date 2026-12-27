# Working on this repository

## Names shared with the workflow files

Testing `main` and the workflow files would cost too much and make the tests hard to read, so they are reviewed side by side instead. The commands, the environment variables, the step outputs and the files that jobs hand over to each other MUST be named in `Main.kt`, and nowhere else in `src/main`.

The job classes MUST take these values and files as arguments, and return what `main` has to output.
