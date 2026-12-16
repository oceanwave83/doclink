# doclink

`doclink` is a command-line tool that scans Markdown files and reports broken links. It checks both local file references and HTTP/HTTPS URLs, and returns a non-zero exit status when broken links are found.

## Requirements

- Java 17 or newer
- Gradle 8 or newer

## Build and test

```sh
gradle test
```

## Run

Scan the current directory:

```sh
gradle run
```

Scan specific files or directories:

```sh
gradle run --args="docs README.md"
```

Skip network checks:

```sh
gradle run --args="--offline ."
```

Set an HTTP timeout in milliseconds:

```sh
gradle run --args="--timeout 3000 docs"
```

## Output

Broken links are reported as `file:line: target -> reason`. The final line summarizes how many links were checked and how many were broken.

## Notes

- Fenced code blocks are ignored.
- Mailto, tel, anchor-only, and data links are treated as valid.
- Relative local links are resolved from the Markdown file containing them.
