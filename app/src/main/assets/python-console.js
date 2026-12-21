importScripts("pyodide.js")
const printLine = text => postMessage({text: String(text).slice(0, 16384) + "\n"})
let runtime
let source
let packages
async function start(code) {
    source = code
    runtime = await loadPyodide({indexURL: location.origin + "/", stdout: printLine, stderr: printLine})
    runtime.setStdin({stdin() {
        postMessage({reading: true})
        const req = new XMLHttpRequest()
        req.open("GET", "/stdin", false)
        req.send(null)
        return req.status === 200 ? req.responseText : undefined
    }})
    runtime.globals.set("_source", code)
    const modules = runtime.runPython("import pyodide.code, sys, json\njson.dumps(sorted(set(pyodide.code.find_imports(_source)) - sys.stdlib_module_names))")
    const catalog = (await (await fetch("/pyodide-lock.json")).json()).packages
    const names = new Map()
    for (const [key, pkg] of Object.entries(catalog)) {
        for (const name of pkg.imports || []) if (!names.has(name)) names.set(name, key)
    }
    const installed = new Set(await (await fetch("/installed")).json())
    packages = JSON.parse(modules).map(name => {
        if (!names.has(name)) throw new Error("Package unavailable: " + name)
        return names.get(name)
    })
    const missing = packages.filter(pkg => !installed.has(catalog[pkg].file_name))
    if (missing.length) postMessage({missing})
    else await run()
}
async function run() {
    if (packages.length) await runtime.loadPackage(packages)
    await runtime.runPythonAsync(source)
    postMessage({ready: true})
}
onmessage = async ({data}) => {
    try {
        if (data.source !== undefined) await start(data.source)
        else if (data.resume) await run()
        else {
            const result = await runtime.runPythonAsync(data.line)
            if (result !== undefined) printLine(result)
            if (result && result.destroy) result.destroy()
            postMessage({ready: true})
        }
    } catch (e) {
        printLine(e)
        postMessage({ready: !!runtime})
    }
}
