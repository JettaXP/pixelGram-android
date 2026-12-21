const worker = new Worker("/python-console.js")
let output = ""
let state = {}
worker.onmessage = ({data}) => {
    if (typeof data.text === "string") output = (output + data.text).slice(-65536)
    else state = data
}
worker.onerror = event => { output += event.message + "\n" }
function poll() {
    const value = {output, state}
    output = ""
    state = {}
    return value
}
