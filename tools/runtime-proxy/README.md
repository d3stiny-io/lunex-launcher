# Lunex runtime proxy

A Cloudflare Worker that serves the Java runtimes from the private Tigris bucket.
The bucket stays private. The app downloads through this Worker, which signs the
request to Tigris with secret keys and serves only these files:

- `java17.tar.xz`, `java21.tar.xz`, `SHA256SUMS.txt`, `NOTICE.txt`

## Deploy (once)

```bash
cd tools/runtime-proxy
npm install
npx wrangler login
npx wrangler secret put TIGRIS_ACCESS_KEY_ID
npx wrangler secret put TIGRIS_SECRET_ACCESS_KEY
npx wrangler deploy
```

`wrangler deploy` prints the address, like `https://lunex-runtimes.<you>.workers.dev`.
Put that address in `RuntimeSource.BASE_URL` in the app.

Use the same Tigris access key as the `TIGRIS_*` repository secrets. It only needs
read access to the bucket for the Worker, but the workflow's key already works.

## Test

```bash
curl -I https://lunex-runtimes.<you>.workers.dev/SHA256SUMS.txt
```

A `200` means the bucket has files and the Worker can read them. A `404` means the
runtime build has not uploaded them yet.
