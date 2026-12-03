"""Use the configured Blender MCP server through the standard MCP stdio client."""
import argparse
import asyncio
import json
import base64
from pathlib import Path
from mcp import ClientSession, StdioServerParameters
from mcp.client.stdio import stdio_client


async def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--tool")
    parser.add_argument("--arguments", type=Path)
    parser.add_argument("--describe", nargs="+")
    parser.add_argument("--code", type=Path)
    parser.add_argument("--image-out", type=Path)
    args = parser.parse_args()
    server = StdioServerParameters(command="uvx", args=["--offline", "mcp-for-blender"])
    log_path=Path(__file__).resolve().parents[1]/"build"/"blender-mcp.log"
    log_path.parent.mkdir(parents=True,exist_ok=True)
    with log_path.open("a",encoding="utf-8") as log:
      async with stdio_client(server,errlog=log) as (reader, writer):
        async with ClientSession(reader, writer) as session:
            await session.initialize()
            if args.tool:
                arguments = json.loads(args.arguments.read_text(encoding="utf-8")) if args.arguments else {}
                if args.code:
                    arguments["code"] = args.code.read_text(encoding="utf-8")
                result = await session.call_tool(args.tool, arguments)
                if args.image_out:
                    images=[content for content in result.content if content.type=="image"]
                    if not images:
                        raise RuntimeError(str(result))
                    args.image_out.parent.mkdir(parents=True,exist_ok=True)
                    args.image_out.write_bytes(base64.b64decode(images[0].data))
                    print(str(args.image_out))
                else:
                    print(json.dumps(result.structuredContent,indent=2) if result.structuredContent else result.model_dump_json(indent=2))
                if result.isError:
                    raise RuntimeError("Blender MCP tool failed")
            else:
                tools = await session.list_tools()
                print(json.dumps([{"name": tool.name, "description": tool.description, "inputSchema": tool.inputSchema}
                                  for tool in tools.tools if not args.describe or tool.name in args.describe], indent=2))


if __name__ == "__main__":
    asyncio.run(asyncio.wait_for(main(), timeout=180))
