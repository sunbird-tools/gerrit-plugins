{
  callPackage,
  gerrit,
  jdk,
}:
callPackage ./nix/plugin.nix { inherit gerrit jdk; } {
  name = "sunbird";
  src = ./src/main/java;
  resources = ./src/main/resources;
  manifest = [
    "Gerrit-Module: tools.sunbird.gerrit.Module"
    "Gerrit-HttpModule: tools.sunbird.gerrit.HttpModule"
  ];
}
