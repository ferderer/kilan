// Asks for the versions of 40 and 200 packages: one file for each, or one request for all. Over one HTTP/2 connection with a delay.
// openssl req -x509 -newkey rsa:2048 -nodes -keyout key.pem -out cert.pem -days 2 -subj /CN=localhost && node updates.js
const http2 = require('http2'), fs = require('fs'), net = require('net');

const versions = Array.from({ length: 30 }, (_, i) => `1.${i}.0 sha256:${'ab'.repeat(32)}`).join('\n');
const server = http2.createSecureServer({ key: fs.readFileSync('key.pem'), cert: fs.readFileSync('cert.pem') });
server.on('stream', (stream, headers) => {
    if (headers[':path'] === '/all') {
        let names = '';
        stream.on('data', part => names += part);
        stream.on('end', () => { stream.respond({ ':status': 200 }); stream.end(names.split('\n').map(n => n + ' 1.29.0').join('\n')); });
    } else {
        const known = headers['if-none-match'] === 'x';
        stream.respond({ ':status': known ? 304 : 200, etag: 'x' });
        stream.end(known ? undefined : versions);
    }
});

/** Passes everything on, but later. */
function wire(port, target, delay) {
    return new Promise(ready => net.createServer(near => {
        const far = net.connect(target);
        for (const [from, to] of [[near, far], [far, near]]) {
            from.setNoDelay();
            from.on('data', part => setTimeout(() => to.writable && to.write(part), delay));
            from.on('close', () => setTimeout(() => to.destroy(), delay));
            from.on('error', () => {});
        }
    }).listen(port, ready));
}

function ask(client, headers, body) {
    return new Promise((done, failed) => {
        const request = client.request(headers);
        request.on('error', failed).on('data', () => {}).on('end', done);
        request.end(body);
    });
}

const ways = {
    'files, first time': (client, names) => Promise.all(names.map(n => ask(client, { ':path': `/${n}/versions` }))),
    'files, unchanged': (client, names) => Promise.all(names.map(n => ask(client, { ':path': `/${n}/versions`, 'if-none-match': 'x' }))),
    'one request': (client, names) => ask(client, { ':path': '/all', ':method': 'POST' }, names.join('\n')),
};

(async () => {
    await new Promise(ready => server.listen(9000, ready));
    await wire(9001, 9000, 50);
    for (const count of [40, 200]) {
        const names = Array.from({ length: count }, (_, i) => `dev.example.p${i}`);
        for (const [way, run] of Object.entries(ways)) {
            const times = [];
            for (let i = 0; i < 7; i++) {
                const begin = process.hrtime.bigint();
                const client = http2.connect('https://localhost:9001', { rejectUnauthorized: false });
                await run(client, names);
                times.push(Number(process.hrtime.bigint() - begin) / 1e6);
                client.close();
            }
            console.log(`${count} packages, ${way}: ${Math.round(times.sort((a, b) => a - b)[3])} ms`);
        }
    }
    process.exit();
})();
