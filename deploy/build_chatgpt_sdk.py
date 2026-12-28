"""Bundle the official local DevKit into a private deployment dependency."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import os


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--sdk-source", required=True)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    source, output = Path(args.sdk_source).resolve(), Path(args.output).resolve()
    output.mkdir(parents=True, exist_ok=True)
    adapted = output / "sdk-source"
    shutil.copytree(source / "packages/local/src", adapted, dirs_exist_ok=True)
    response_source = adapted / "responses.ts"
    text = response_source.read_text()
    patches = [
        ('typeof message.content !== "string"', '(typeof message.content !== "string" && !Array.isArray(message.content))'),
        ('      stream: true,', '      stream: true,\n      ...((options as any).maxOutputTokens ? { max_output_tokens: (options as any).maxOutputTokens } : {}),\n      ...((options as any).reasoningEffort ? { reasoning: { effort: (options as any).reasoningEffort } } : {}),'),
        ('    let text = "";', '    let text = "";\n    let usage: unknown;'),
        ('        completed = true;', '        usage = (event as any).response?.usage;\n        completed = true;'),
        ('    return { text };', '    return { text, usage };'),
    ]
    for old, new in patches:
        if text.count(old) != 1:
            raise SystemExit("Official SDK source changed; review adaptation before building")
        text = text.replace(old, new)
    response_source.write_text(text)
    entry = output / "mcqq-sdk-entry.mjs"
    entry.write_text("export { createChatGPT } from './sdk-source/index.ts';\n"
                     "export { EnvHttpProxyAgent, setGlobalDispatcher } from 'undici';\n")
    esbuild = source / "node_modules/esbuild/bin/esbuild"
    command = ["node", str(esbuild), str(entry), "--bundle", "--platform=node", "--format=esm",
               "--target=node22", "--outfile=" + str(output / "sdk.mjs"),
               "--banner:js=import {createRequire as __mcqqCreateRequire} from 'node:module';const require=__mcqqCreateRequire(import.meta.url);"]
    subprocess.run(command, check=True, cwd=source, env={**os.environ, "NODE_PATH": str(source / "node_modules")})
    for name in ("LICENSE", "THIRD_PARTY_NOTICES.md"):
        shutil.copyfile(source / name, output / name)
    commit = subprocess.check_output(["git", "-C", str(source), "rev-parse", "HEAD"], text=True).strip()
    receipt = {"source": "https://github.com/openai/sign-in-with-chatgpt-devkit", "commit": commit,
               "bundle_sha256": hashlib.sha256((output / "sdk.mjs").read_bytes()).hexdigest(),
               "adaptation": ["Responses max_output_tokens", "Responses reasoning.effort", "text/image inputs", "completed response usage"],
               "lockfile_sha256": hashlib.sha256((source / "package-lock.json").read_bytes()).hexdigest()}
    (output / "provenance.json").write_text(json.dumps(receipt, indent=2) + "\n")
    print(json.dumps(receipt))


if __name__ == "__main__":
    main()
