{
  callPackage,
  gerrit,
  jdk,
}:
callPackage ../nix/plugin.nix { inherit gerrit jdk; } {
  name = "opengraph";
  src = ./src/main/java;
  manifest = [
    "Gerrit-ApiModule: tools.sunbird.opengraph.ApiModule"
    "Gerrit-HttpModule: tools.sunbird.opengraph.HttpModule"
  ];
}
