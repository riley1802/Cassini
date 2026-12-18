"""Tests for the central tool registry and Job 2 tools."""

import json

from hub import tools


def test_registry_lists_tools_and_validates_every_schema():
    registered = tools.list_tools()
    names = [t.name for t in registered]
    assert "search_history" in names
    assert len(names) == len(set(names))

    schemas = tools.schemas()
    assert len(schemas) == len(registered)
    for tool, schema in zip(registered, schemas):
        tools.validate_tool(tool)
        assert schema["type"] == "function"
        fn = schema["function"]
        assert fn["name"] == tool.name
        assert fn["description"] == tool.description
        assert fn["parameters"] == tool.parameters


async def test_registry_rejects_unknown_tool_and_non_object_args():
    ctx = tools.ToolContext(hub=None, store=None)
    missing = json.loads(await tools.run("does_not_exist", {}, ctx))
    assert "unknown tool" in missing["error"]
    bad_args = json.loads(await tools.run("search_history", ["not", "dict"], ctx))
    assert "JSON object" in bad_args["error"]
