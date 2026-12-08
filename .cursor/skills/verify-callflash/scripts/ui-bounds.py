#!/usr/bin/env python3
"""Read one node from a uiautomator dump. Does not talk to a device."""

import argparse
import re
import sys
import xml.etree.ElementTree as ET


def matches(node, resource_id, text_contains):
    if resource_id is not None and node.attrib.get("resource-id") != resource_id:
        return False
    if text_contains is not None:
        hay = node.attrib.get("text", "") + "\n" + node.attrib.get("content-desc", "")
        if text_contains not in hay:
            return False
    return True


def center(bounds):
    found = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", bounds or "")
    if not found:
        raise ValueError(f"bad bounds: {bounds!r}")
    x1, y1, x2, y2 = (int(part) for part in found.groups())
    return (x1 + x2) // 2, (y1 + y2) // 2


def main():
    parser = argparse.ArgumentParser(description="Read one uiautomator node")
    parser.add_argument("mode", choices=("center", "text", "attr"))
    parser.add_argument("--xml", required=True)
    parser.add_argument("--resource-id")
    parser.add_argument("--text-contains")
    parser.add_argument("--name", help="attribute name for attr mode")
    args = parser.parse_args()
    if args.resource_id is None and args.text_contains is None:
        parser.error("pass --resource-id or --text-contains")
    if args.mode == "attr" and not args.name:
        parser.error("attr mode requires --name")
    try:
        tree = ET.parse(args.xml)
    except ET.ParseError as exc:
        print(f"xml: {exc}", file=sys.stderr)
        return 1
    found = [
        node
        for node in tree.iter("node")
        if matches(node, args.resource_id, args.text_contains)
    ]
    if len(found) != 1:
        print(f"matches={len(found)}", file=sys.stderr)
        return 2
    node = found[0]
    if args.mode == "center":
        try:
            x, y = center(node.attrib.get("bounds"))
        except ValueError as exc:
            print(str(exc), file=sys.stderr)
            return 1
        print(f"{x} {y}")
    elif args.mode == "text":
        print(node.attrib.get("text", ""))
    else:
        if args.name not in node.attrib:
            print(f"missing attr {args.name}", file=sys.stderr)
            return 1
        print(node.attrib[args.name])
    return 0


if __name__ == "__main__":
    sys.exit(main())
