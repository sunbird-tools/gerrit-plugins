load("@com_googlesource_gerrit_bazlets//:gerrit_plugin.bzl", "gerrit_plugin")
load("@rules_java//java:defs.bzl", "java_library")

API_SRCS = glob(["src/main/java/tools/sunbird/opengraph/api/*.java"])

# What other plugins compile against. Gerrit hands them these classes from the opengraph plugin
# at runtime, so it is neverlink and must not be bundled into their jars.
java_library(
    name = "api",
    srcs = API_SRCS,
    neverlink = True,
    visibility = ["//visibility:public"],
)

gerrit_plugin(
    name = "opengraph",
    srcs = glob(["src/main/java/**/*.java"]),
    manifest_entries = [
        "Gerrit-PluginName: opengraph",
        "Gerrit-ApiModule: tools.sunbird.opengraph.ApiModule",
        "Gerrit-HttpModule: tools.sunbird.opengraph.HttpModule",
    ],
)
