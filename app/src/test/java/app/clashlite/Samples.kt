package app.clashlite.demo

const val SAMPLE_URL = "https://example.org/demo.yaml"
const val SAMPLE_YAML = """proxies:
  - {name: Tokyo, type: ss, server: example.org, port: 443}
  - {name: Osaka, type: ss, server: example.net, port: 443}
rules:
  - MATCH,DIRECT"""
