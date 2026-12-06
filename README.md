# gerrit-plugins

The Gerrit plugin behind [review.sunbird.tools](https://review.sunbird.tools), built as one
`sunbird` jar.

- `AutoSubmit` submits open changes that carry Auto-Submit +1 once they are submittable, as the
  `sunbird-ci` account.
- `DiscordNotify` posts new changes, reviews by people other than the owner, and merges to the
  Discord webhook in `plugin.sunbird.discordWebhook` of `secure.config`.

`nix develop -c bazelisk build //:sunbird` builds `bazel-bin/sunbird.jar` against the Gerrit
plugin API from Maven, through [bazlets](https://gerrit.googlesource.com/bazlets).

`nix build` and `package.nix` compile the same sources against the jars of a Gerrit war:

```nix
pkgs.callPackage "${src}/package.nix" {
  gerrit = config.services.gerrit.package;
  jdk = config.services.gerrit.jvmPackage;
}
```
