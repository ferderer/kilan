const fs=require('fs');const w=fs.createWriteStream('/dev/full',{flags:'r+'});w.on('error',e=>console.log('node stream error event:',e.code));w.write('0123456789');w.end();
console.log('node invalid UTF-8:',Buffer.from(fs.readFileSync('/tmp/io/bad.txt','utf8')));const p=require('path');console.log('node join/resolve',p.join('/data','/etc/passwd'),p.resolve('/data','/etc/passwd'))
