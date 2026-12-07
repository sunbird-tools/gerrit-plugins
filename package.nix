{
  gerrit,
  jdk,
  runCommand,
}:
runCommand "sunbird-gerrit-plugin.jar" { nativeBuildInputs = [ jdk ]; } ''
  mkdir war classes
  cp -r ${./src/main/resources/static} static
  (cd war && jar xf ${gerrit}/webapps/gerrit-*.war WEB-INF/lib)
  javac -source 21 -target 21 -nowarn -d classes \
    -cp $(echo war/WEB-INF/lib/*.jar | tr ' ' :) $(find ${./src/main/java} -name '*.java')
  printf '%s\n' 'Gerrit-PluginName: sunbird' 'Gerrit-ApiType: plugin' \
    'Gerrit-Module: tools.sunbird.gerrit.Module' \
    'Gerrit-HttpModule: tools.sunbird.gerrit.HttpModule' > manifest
  jar cfm $out manifest -C classes . static
''
