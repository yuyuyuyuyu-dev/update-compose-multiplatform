# Working on this repository

## Design

What tests can guarantee MUST NOT be left to code review.
`main` and the workflow files cannot be tested at a reasonable cost, so they MUST be as thin as possible, with everything else in code that the tests run.
They MUST still show the whole flow of this workflow to someone who reads nothing else.
