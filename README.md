# gerrit-plugins

The Gerrit plugins behind [review.sunbird.tools](https://review.sunbird.tools): `sunbird` and
`opengraph`.

- `AutoSubmit` submits open changes that carry Auto-Submit +1 once they are submittable, as the
  `sunbird-ci` account.
- `DiscordNotify` posts new changes, reviews by people other than the owner, and merges to the
  Discord webhook in `plugin.sunbird.discordWebhook` of `secure.config`.

`opengraph` serves link previews of changes at `/plugins/opengraph/og/<change path>`, for a
proxy to send crawlers to. `plugin.opengraph.siteName` in `gerrit.config` names the site. Other
plugins add fields and links by binding a `tools.sunbird.opengraph.api.PreviewContributor`
in a `DynamicSet`, compiling against `@sunbird-gerrit-plugins//opengraph:api`.

`nix develop -c bazelisk build //:sunbird //opengraph` builds `bazel-bin/sunbird.jar` and `bazel-bin/opengraph/opengraph.jar` against the Gerrit
plugin API from Maven, through [bazlets](https://gerrit.googlesource.com/bazlets).

`nix build .#sunbird .#opengraph` and the `package.nix` files compile the same sources against the jars of a Gerrit war:

```nix
pkgs.callPackage "${src}/package.nix" {
  gerrit = config.services.gerrit.package;
  jdk = config.services.gerrit.jvmPackage;
}
```
