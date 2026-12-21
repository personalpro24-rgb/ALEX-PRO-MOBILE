import sys,pathlib,gzip,json,base64,hashlib
source,patch,dest=map(pathlib.Path,sys.argv[1:4])
data=source.read_bytes()
spec=json.loads(gzip.decompress(patch.read_bytes()))
assert hashlib.sha256(data).hexdigest()==spec['input_sha256'], 'Unsigned APK does not match signed build'
result=b''.join(base64.b64decode(s['data'],validate=True) if 'data' in s else data[s['offset']:s['offset']+s['size']] for s in spec['segments'])
assert hashlib.sha256(result).hexdigest()==spec['output_sha256'], 'Reconstructed APK hash mismatch'
dest.write_bytes(result)
