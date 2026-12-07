load("@com_googlesource_gerrit_bazlets//:gerrit_plugin.bzl", "gerrit_plugin")

gerrit_plugin(
    name = "sunbird",
    srcs = glob(["src/main/java/**/*.java"]),
    manifest_entries = [
        "Gerrit-PluginName: sunbird",
        "Gerrit-Module: tools.sunbird.gerrit.Module",
        "Gerrit-HttpModule: tools.sunbird.gerrit.HttpModule",
    ],
    resources = glob(["src/main/resources/**/*"]),
)
