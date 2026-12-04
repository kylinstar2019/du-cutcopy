# 项目内工具链环境：便携 Node 24、JDK 21、JADX JAR
# 用法：在项目根目录执行  . .\tools-env.ps1
$projectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path

$env:PATH = (Join-Path $projectRoot 'tools\node\node-v24.23.0-win-x64') + ';' + $env:PATH
$env:JAVA_HOME = Join-Path $projectRoot 'tools\jdk\jdk-21.0.13.1+2'
$env:REA_JADX_MCP_JAR = Join-Path $projectRoot 'tools\android\jadx-headless-mcp-0.8.0-all.jar'

# 大型 multidex APK 冷加载较慢，放宽单次操作时限
$env:REA_JADX_OPERATION_TIMEOUT_MS = '600000'

function rea {
  & (Join-Path $projectRoot 'tools\rea\node_modules\.bin\rea.cmd') @args
}
