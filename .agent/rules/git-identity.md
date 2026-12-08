# Git Commit Identity Rule

1. **Never override Git identity.**
   - Do **NOT** pass `-c user.name=...`, `-c user.email=...`, or `--author=...` to any `git` command.
   - Do **NOT** set `GIT_AUTHOR_NAME`, `GIT_AUTHOR_EMAIL`, `GIT_COMMITTER_NAME`, or `GIT_COMMITTER_EMAIL`.
   - Always run plain `git commit -m "..."` so Git inherits the repository/global identity (`Dhruv Bijapur <juug24btech22417@jainuniversity.ac.in>`).

2. **Pre-commit verification (mandatory before every `git commit`).**
   - Run `git var GIT_AUTHOR_IDENT` and `git var GIT_COMMITTER_IDENT` and confirm both resolve to the user's configured identity (`Dhruv Bijapur <juug24btech22417@jainuniversity.ac.in>`).

3. **Post-commit verification (mandatory after every `git commit`, before `git push`).**
   - Run `git log -1 --format="%H | %an <%ae> | %cn <%ce>"` and confirm both author (`%an <%ae>`) and committer (`%cn <%ce>`) match the user's configured identity before pushing.
