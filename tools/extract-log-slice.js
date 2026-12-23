// Extract a time slice of OEM SerialPortData lines for replay fixtures.
// Keeps only valid envelope lines and drops CAN 0x204 (VIN fragments).
// Usage: node tools/extract-log-slice.js <sourceLog> <startEpoch> <endEpoch> <outFile>
const fs = require('node:fs');
const readline = require('node:readline');
const zlib = require('node:zlib');

const [source, startStr, endStr, outFile] = process.argv.slice(2);
if (!source || !startStr || !endStr || !outFile) {
  console.error('usage: node tools/extract-log-slice.js <sourceLog> <startEpoch> <endEpoch> <outFile>');
  process.exit(2);
}
const start = parseFloat(startStr);
const end = parseFloat(endStr);
let kept = 0;
let droppedVin = 0;
let envelopes = 0;
const sink = fs.createWriteStream(outFile);
const out = outFile.endsWith('.gz') ? zlib.createGzip() : sink;
if (out !== sink) out.pipe(sink);

const rl = readline.createInterface({
  input: fs.createReadStream(source, { encoding: 'utf8' }),
  crlfDelay: Infinity
});

rl.on('line', (line) => {
  const t = parseFloat(line);
  if (!Number.isFinite(t) || t < start || t > end) return;
  const marker = 'receiveData:';
  const at = line.indexOf(marker);
  if (at < 0) return;
  const tokens = line.slice(at + marker.length).trim().split(/\s+/);
  if (tokens.length < 6 || tokens.length > 256) return;
  const bytes = tokens.map((tok) => (/^0x[0-9a-f]{2}$/.test(tok) ? parseInt(tok.slice(2), 16) : -1));
  if (bytes.some((v) => v < 0)) return;
  if (bytes[0] !== 0xf2 || bytes[1] !== 0x00 || bytes[2] !== 0xa1) return;
  if (bytes[3] + 5 !== bytes.length) return;
  let sum = 0;
  for (let i = 1; i < bytes.length; i++) sum += bytes[i];
  if ((sum & 0xff) !== 0xff) return;
  envelopes++;
  if (bytes[4] === 0x1d) {
    if (bytes.length < 13) return;
    const canId = (bytes[7] << 8) | bytes[8];
    if (canId === 0x204) {
      droppedVin++;
      return;
    }
  }
  out.write(line.replace(/\r$/, '') + '\n');
  kept++;
});

rl.on('close', () => {
  out.end();
  console.log(`${outFile}: kept=${kept} droppedVin=${droppedVin} envelopes=${envelopes}`);
});
