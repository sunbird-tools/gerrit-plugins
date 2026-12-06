# gerrit-plugins

The Gerrit plugin behind [review.sunbird.tools](https://review.sunbird.tools), built as one
`sunbird` jar.

- `AutoSubmit` submits open changes that carry Auto-Submit +1 once they are submittable, as the
  `sunbird-ci` account.
- `DiscordNotify` posts new changes, reviews by people other than the owner, and merges to the
  Discord webhook in `plugin.sunbird.discordWebhook` of `secure.config`.

`package.nix` compiles the sources against the jars of the Gerrit war it is given:

```nix
pkgs.callPackage "${src}/package.nix" {
  gerrit = config.services.gerrit.package;
  jdk = config.services.gerrit.jvmPackage;
}
```
