# Releasing Pearl on GitHub

Players' copies look for updates at github.com/OWNER/NAME/releases. Everything they accept is signed with a key that only you have.

## Once

1. **Check the name.** gradle.properties says `githubRepository=Lunarion31/pearl`. Change it now if the repository will be called something else. It ends up in every JAR, and copies already out there keep looking at the old place.
2. **Make the key.** It must lie outside this project, and there is only one, forever.

   ```bash
   ./gradlew newReleaseKey -Pkey=~/metalpearl.key
   ```

   Keep a second copy somewhere safe, such as a password manager. Whoever has this file can send updates to every player. Without it nobody can, and players would have to install a new version by hand.
3. **Check the name in NOTICE.txt.** It says who holds the copyright, now `Lunarion31`. Your real name or another name works too.
4. **Hide your email address.** Every commit shows the address from your git settings to everyone, and that cannot be taken back later. This uses GitHub's private address instead, for this project only.

   ```bash
   git config user.email "$(gh api user --jq '"\(.id)+\(.login)@users.noreply.github.com"')"
   ```

5. **Put the source on GitHub.** The first command makes the first commit, the second creates the public repository and uploads it. HANDOFF.md, logs and test runs stay on this Mac.

   ```bash
   git add . && git commit -m "Pearl 0.21.0"
   ```

   ```bash
   gh repo create Lunarion31/pearl --public --source . --remote origin --push
   ```

   If the repository is still called metalpearl, rename it instead. GitHub forwards the old address:

   ```bash
   gh repo rename pearl
   ```

## Each release

1. Raise the version in build.gradle and src/main/resources/fabric.mod.json. A version that is online can never be changed, only followed by a higher one.
2. Commit and push. The license promises the source of every release, so the next step refuses code that is not on GitHub.
3. Prepare it. This builds, runs all tests, reads the list that is online, adds the new version and signs it. The very first time, add `-Pfirst`.

   ```bash
   ./gradlew prepareRelease -Pkey=~/metalpearl.key
   ```

   At the end it prints the command that puts the release online as a draft. You can look at it on github.com first, and players see it once you press Publish there.
4. Check it the way a player's copy does, after it is published:

   ```bash
   ./gradlew verifyRelease
   ```

## Good to know

- The license is the GPL, version 3 or later. Whoever shares a changed Pearl must share its source under the same license. Code that others send you comes under it too, and then only all of you together can change the license.
- Someone who publishes their own version should set githubRepository to theirs, delete release-key.txt and make a key, or their players will be offered your updates.
- Three files belong to every release: the JAR, releases.txt and releases.txt.sig. The .mrpack beside them is for new players. Launchers such as Prism and the Modrinth App open it and set up Fabric, Pearl and Sodium in one step. Do not mark a release as a pre-release unless players should not get it.
- Older releases must stay online. The list still offers them to players on older Minecraft versions.
- To take back a bad version, publish a higher one. Players whose copy fails twice at the start go back by themselves.
- Like any website, GitHub sees the internet address of whoever downloads. Pearl itself sends nothing.
- The Sodium that Pearl offers is written down in src/keeper/resources/pearl-keeper/sodium.properties. To offer another one, test it first, then change version, size, checksums and address there. The address must be the original file on Modrinth. Do not put Sodium into the JAR, its license does not allow that here.
- After changing native/Cargo.lock, run `python3 native/notices.py` to refresh THIRD-PARTY.txt.
