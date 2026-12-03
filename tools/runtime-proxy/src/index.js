// AWS Signature Version 4 for a GET request, using only Web Crypto.
const enc = new TextEncoder();

function toHex(buffer) {
  return [...new Uint8Array(buffer)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

async function sha256Hex(text) {
  return toHex(await crypto.subtle.digest("SHA-256", enc.encode(text)));
}

async function hmac(key, text) {
  const k = await crypto.subtle.importKey(
    "raw",
    typeof key === "string" ? enc.encode(key) : key,
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"],
  );
  return new Uint8Array(await crypto.subtle.sign("HMAC", k, enc.encode(text)));
}

/**
 * Returns the Authorization header value for a request with no query string.
 * `headers` holds the lowercase headers to sign (must include host and x-amz-date).
 */
async function authorization({ method, url, headers, payloadHash, accessKeyId, secretAccessKey, region, service }) {
  const u = new URL(url);
  const amzDate = headers["x-amz-date"];
  const dateStamp = amzDate.slice(0, 8);
  const names = Object.keys(headers).sort();
  const canonicalHeaders = names.map((n) => `${n}:${headers[n].trim()}\n`).join("");
  const signedHeaders = names.join(";");
  const canonicalRequest = [method, u.pathname, "", canonicalHeaders, signedHeaders, payloadHash].join("\n");
  const scope = `${dateStamp}/${region}/${service}/aws4_request`;
  const stringToSign = ["AWS4-HMAC-SHA256", amzDate, scope, await sha256Hex(canonicalRequest)].join("\n");

  const kDate = await hmac("AWS4" + secretAccessKey, dateStamp);
  const kRegion = await hmac(kDate, region);
  const kService = await hmac(kRegion, service);
  const kSigning = await hmac(kService, "aws4_request");
  const signature = toHex(await hmac(kSigning, stringToSign));

  return `AWS4-HMAC-SHA256 Credential=${accessKeyId}/${scope}, SignedHeaders=${signedHeaders}, Signature=${signature}`;
}

// Only these files are served. Everything else in the bucket stays private.
const ALLOWED = new Set(["java8.tar.xz", "java17.tar.xz", "java21.tar.xz", "SHA256SUMS.txt", "NOTICE.txt"]);
const PREFIX = "/download/runtime/";

export default {
  async fetch(request, env) {
    if (request.method !== "GET" && request.method !== "HEAD") {
      return new Response("Method not allowed", { status: 405 });
    }

    const path = new URL(request.url).pathname;
    if (!path.startsWith(PREFIX)) {
      return new Response("Not found", { status: 404 });
    }
    const name = path.slice(PREFIX.length);
    if (!ALLOWED.has(name)) {
      return new Response("Not found", { status: 404 });
    }

    const key = `/${env.TIGRIS_BUCKET}/${name}`;
    const url = `${env.TIGRIS_ENDPOINT}${key}`;
    const host = new URL(env.TIGRIS_ENDPOINT).host;
    const amzDate = new Date().toISOString().replace(/[:-]|\.\d{3}/g, "");
    const payloadHash = "UNSIGNED-PAYLOAD";

    const auth = await authorization({
      method: "GET",
      url,
      headers: { host, "x-amz-content-sha256": payloadHash, "x-amz-date": amzDate },
      payloadHash,
      accessKeyId: env.TIGRIS_ACCESS_KEY_ID,
      secretAccessKey: env.TIGRIS_SECRET_ACCESS_KEY,
      region: "auto",
      service: "s3",
    });

    const upstream = await fetch(url, {
      method: "GET",
      headers: { "x-amz-date": amzDate, "x-amz-content-sha256": payloadHash, Authorization: auth },
    });
    if (upstream.status === 404) {
      return new Response("Not found", { status: 404 });
    }
    if (!upstream.ok) {
      return new Response("Storage unavailable", { status: 502 });
    }

    const headers = new Headers({
      "Content-Type": "application/octet-stream",
      "Cache-Control": "public, max-age=300",
    });
    const length = upstream.headers.get("content-length");
    if (length) headers.set("Content-Length", length);

    return new Response(request.method === "HEAD" ? null : upstream.body, { status: 200, headers });
  },
};
