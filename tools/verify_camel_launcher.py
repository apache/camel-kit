#!/usr/bin/env python3
"""Exercise the packaged Kit plugin and the MCP commands it installs in a real Qwen workspace."""
import argparse
import json
import os
from pathlib import Path
import queue
import re
import shutil
import subprocess
import tempfile
import threading


def check_server(name, spec, project, env, camel, citrus, executable="java"):
    if spec["command"] != executable:
        raise AssertionError(f"{name}: expected {executable}, got {spec['command']}")
    with tempfile.TemporaryFile(mode="w+") as stderr, subprocess.Popen(
        [spec["command"], *spec["args"]], cwd=project, env=env, stdin=subprocess.PIPE,
        stdout=subprocess.PIPE, stderr=stderr, text=True,
    ) as proc:
        messages = queue.Queue()

        def receive():
            for line in proc.stdout:
                messages.put(line)
            messages.put(None)

        threading.Thread(target=receive, daemon=True).start()

        def send(message):
            proc.stdin.write(json.dumps({"jsonrpc": "2.0", **message}) + "\n")
            proc.stdin.flush()

        def call(request_id, method, params):
            send({"id": request_id, "method": method, "params": params})
            while True:
                line = messages.get(timeout=180)
                if line is None:
                    stderr.seek(0)
                    raise RuntimeError(f"{name} stopped: {stderr.read()[-2500:]}")
                reply = json.loads(line)
                if reply.get("jsonrpc") != "2.0":
                    raise ValueError(f"{name}: invalid protocol output")
                if reply.get("id") == request_id:
                    if "result" not in reply or reply["result"].get("isError"):
                        raise RuntimeError(f"{name}: {reply}")
                    return reply["result"]

        try:
            call(1, "initialize", {"protocolVersion": "2024-11-05", "capabilities": {},
                                   "clientInfo": {"name": "launcher-test", "version": "1"}})
            send({"method": "notifications/initialized"})
            tools = {tool["name"] for tool in call(2, "tools/list", {})["tools"]}
            tool, arguments = {
                "camel": ("camel_catalog_components", {"filter": "direct", "runtime": "main",
                          "camelVersion": camel, "platformBom": f"org.apache.camel:camel-bom:{camel}"}),
                "camel-knowledge": ("camel_docs_search", {"query": "direct component", "max_results": 2}),
                "citrus": ("citrus_catalog_action_schema", {"name": "echo", "version": citrus}),
            }[name]
            assert tool in tools, (name, tool)
            result = call(3, "tools/call", {"name": tool, "arguments": arguments})
            value = json.loads(result["content"][0]["text"])
            if name == "camel":
                assert value["camelVersion"] == camel and any(c["name"] == "direct" for c in value["components"])
            elif name == "camel-knowledge":
                assert value["found"] and value["results"][0]["content"].strip()
            else:
                assert value["properties"]["message"]["type"] == "string" and "message" in value["required"]
            print(f"{name}: {len(tools)} tools, {tool} passed", flush=True)
        finally:
            proc.terminate()
            try:
                proc.wait(timeout=15)
            except subprocess.TimeoutExpired:
                proc.kill()


def check_migration(host, project, env):
    skills = project / ".qwen/skills"
    entry = ".qwen/skills/camel-migrate/SKILL.md"
    shortcut = project / ".qwen/commands/camel-migrate.md"
    assert entry in shortcut.read_text(), f"{shortcut} does not load {entry}"
    guide = "camel-brainstorm/guides/migration-mule-graph-analysis.md"
    assert guide in (project / entry).read_text(), f"{entry} does not reference {guide}"
    graph_guide = skills / "shared/graph-availability.md"
    assert "`camel kit`" in graph_guide.read_text(), f"Missing installed Camel CLI prefix in {graph_guide}"
    query = ["graph", "find", "--type", "mule:flow", "--graph-file"]
    invocation = "[*COMMAND_PREFIX_ARGV, " + ", ".join(map(json.dumps, query)) + ", GRAPH_FILE]"
    assert invocation in (skills / guide).read_text(), f"Missing Mule inventory command in {guide}: {invocation}"

    source = project / "orders"
    fixture = Path(__file__).resolve().parents[1] / "kit/camel-kit-graph/src/test/resources/testdata/mule4"
    shutil.copytree(fixture, source)
    graph = ".camel-kit/project-graph.json"
    subprocess.run([host, "kit", "graph", "generate", "--require-parser", "mule-xml"],
                   cwd=source, env=env, check=True, timeout=90)
    result = subprocess.run([host, "kit", *query, graph], cwd=source, env=env, check=True, timeout=90,
                            stdout=subprocess.PIPE, text=True)
    flows = json.loads(result.stdout)["nodes"]
    assert any(node["id"] == "mule-flow:order-ingestion-flow" and node["type"] == "mule:flow" for node in flows)
    print("Installed /camel-migrate inventory found the Mule orders flow", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    hosts = parser.add_mutually_exclusive_group(required=True)
    hosts.add_argument("--launcher", type=Path, help="Aesh-compatible Camel distribution script")
    hosts.add_argument("--jbang-host", type=Path, help="Aesh-compatible camel executable backed by JBang")
    parser.add_argument("--plugin", required=True, help="the packaged Kit plugin GAV to install")
    parser.add_argument("--work-dir", required=True, type=Path, help="new directory for the user home and workspace")
    parser.add_argument("--maven-repository", type=Path, help="optional Maven repository containing a local plugin build")
    parser.add_argument("--knowledge-index", type=Path, help="optional prebuilt Lucene index containing Camel docs")
    parser.add_argument("--qwen", type=Path, help="Qwen CLI executable for a native host connection check")
    args = parser.parse_args()
    if args.launcher and shutil.which("jbang"):
        parser.error("run with a JDK and system utilities on PATH, without a JBang installation")
    if args.jbang_host and not shutil.which("jbang"):
        parser.error("--jbang-host requires jbang on PATH")
    host = str((args.launcher or args.jbang_host).resolve(strict=True))
    backend = "launcher" if args.launcher else "jbang"
    root = args.work_dir.resolve()
    root.mkdir(parents=True, exist_ok=False)
    home = root / "user home"
    home.mkdir()
    env = os.environ.copy()
    env.pop("CAMEL_KIT_LAUNCHER", None)
    env["HOME"] = str(home)
    env["JDK_JAVA_OPTIONS"] = env.get("JDK_JAVA_OPTIONS", "") + f' "-Duser.home={home}"'
    if args.maven_repository:
        repository = str(args.maven_repository.resolve(strict=True))
        env["JDK_JAVA_OPTIONS"] += f' "-Dmaven.repo.local={repository}"'
        if args.jbang_host:
            env["JBANG_REPO"] = repository
    if args.knowledge_index:
        env["KNOWLEDGE_INDEX_PATH"] = str(args.knowledge_index.resolve(strict=True))
    project = root / "qwen project"
    subprocess.run([host, "plugin", "add", "kit", "--gav", args.plugin], cwd=root, env=env, check=True, timeout=180)
    subprocess.run([host, "kit", "init", str(project), "--ai", "qwen", "--with-citrus-mcp", "--no-fetch"],
                   cwd=root, env=env, check=True, timeout=180)
    props = dict(line.split("=", 1) for line in (project / ".camel-kit/config.properties").read_text().splitlines()
                 if line and not line.startswith("#"))
    assert props["camel.cli"] == backend
    check_migration(host, project, env)
    servers = json.loads((project / ".qwen/settings.json").read_text())["mcpServers"]
    assert set(servers) == {"camel", "camel-knowledge", "citrus"}
    if args.qwen:
        # Approvals are scoped to these generated servers and the temporary home.
        qwen = str(args.qwen.resolve(strict=True))
        for name in servers:
            subprocess.run([qwen, "mcp", "approve", name], cwd=project, env=env, check=True, timeout=60)
        listed = subprocess.run([qwen, "mcp", "list"], cwd=project, env=env, check=True,
                                capture_output=True, text=True, timeout=180).stdout
        for name in servers:
            if not re.search(rf"(?m)^.*? {re.escape(name)}: .*? - Connected\s*$", listed):
                raise AssertionError(f"Qwen did not connect to {name}: {listed}")
            print(f"Qwen connected to {name}", flush=True)
    if args.jbang_host:
        check_server("camel", servers["camel"], project, env, props["project.camelVersion"], props["citrus.mcp.version"],
                     executable="jbang")
        return
    for offline in ("false", "true"):
        env["CAMEL_KIT_OFFLINE"] = offline
        for name, spec in servers.items():
            check_server(name, spec, project, env, props["project.camelVersion"], props["citrus.mcp.version"])


if __name__ == "__main__":
    main()
