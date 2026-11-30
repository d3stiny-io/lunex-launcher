import { AwsClient } from "aws4fetch";

// Only these files are served. Everything else in the bucket stays private.
const ALLOWED = new Set(["java17.tar.xz", "java21.tar.xz", "SHA256SUMS.txt", "NOTICE.txt"]);

export default {
  async fetch(request, env) {
    if (request.method !== "GET" && request.method !== "HEAD") {
      return new Response("Method not allowed", { status: 405 });
    }

    const name = decodeURIComponent(new URL(request.url).pathname.slice(1));
    if (!ALLOWED.has(name)) {
      return new Response("Not found", { status: 404 });
    }

    const s3 = new AwsClient({
      accessKeyId: env.TIGRIS_ACCESS_KEY_ID,
      secretAccessKey: env.TIGRIS_SECRET_ACCESS_KEY,
      service: "s3",
      region: "auto",
    });

    const upstream = await s3.fetch(`${env.TIGRIS_ENDPOINT}/${env.TIGRIS_BUCKET}/${name}`, {
      method: "GET",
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

    return new Response(request.method === "HEAD" ? null : upstream.body, {
      status: 200,
      headers,
    });
  },
};
