(() => {
    "use strict";

    const runtime = globalThis.__meiloxCompat;
    const cryptoJs = globalThis.__meiloxCryptoJs;
    const events = Object.freeze({inited: "inited", request: "request", updateAlert: "updateAlert"});
    const platforms = ["wy", "tx", "kw", "kg", "mg"];
    const knownQualities = ["128k", "320k", "flac", "flac24bit"];
    const qualityAliases = {hires: "flac24bit", flac24bit: "flac24bit", flac: "flac", "320k": "320k", "128k": "128k"};
    const buffer = Object.freeze({
        from(value, encoding) { return Buffer.from(value, encoding); },
        bufToString(bytes, encoding) { return Buffer.from(bytes).toString(encoding); }
    });

    function words(bytes) {
        return cryptoJs.lib.WordArray.create(new Uint8Array(Buffer.from(bytes)));
    }

    function derField(bytes, offset, tag) {
        if (bytes[offset++] !== tag || offset >= bytes.length) throw new Error("Invalid RSA key");
        let size = bytes[offset++];
        if (size & 128) {
            const lengthBytes = size & 127;
            if (lengthBytes < 1 || lengthBytes > 2 || lengthBytes > bytes.length - offset) throw new Error("Invalid RSA key");
            size = 0;
            for (let index = 0; index < lengthBytes; ++index) size = (size << 8) | bytes[offset++];
        }
        if (size > bytes.length - offset) throw new Error("Invalid RSA key");
        return {value: bytes.subarray(offset, offset + size), next: offset + size};
    }

    function rsaEncrypt(value, key) {
        if (typeof key !== "string" || key.length > 4096) throw new Error("Invalid RSA key");
        const pem = Buffer.from(key.replace(/-----[^-]+-----|\s/g, ""), "base64");
        let fields = derField(pem, 0, 48).value;
        if (fields[0] === 48) {
            const algorithm = derField(fields, 0, 48);
            const publicKey = derField(fields, algorithm.next, 3).value;
            if (publicKey[0] !== 0) throw new Error("Invalid RSA key");
            fields = derField(publicKey, 1, 48).value;
        }
        const rawModulus = derField(fields, 0, 2);
        const modulusBytes = rawModulus.value[0] === 0 ? rawModulus.value.subarray(1) : rawModulus.value;
        const exponentBytes = derField(fields, rawModulus.next, 2).value;
        if (modulusBytes.length < 64 || modulusBytes.length > 512 || !exponentBytes.length || exponentBytes.length > 4) {
            throw new Error("Unsupported RSA key size");
        }
        const parseIntBytes = bytes => BigInt("0x" + (Buffer.from(bytes).toString("hex") || "00"));
        const input = Buffer.from(value);
        if (input.length > modulusBytes.length) throw new Error("RSA message is too long");
        let base = parseIntBytes(input);
        const modulus = parseIntBytes(modulusBytes);
        let exponent = parseIntBytes(exponentBytes);
        if (base >= modulus || exponent < 3n) throw new Error("Invalid RSA input");
        let result = 1n;
        while (exponent) {
            if (exponent & 1n) result = (result * base) % modulus;
            base = (base * base) % modulus;
            exponent >>= 1n;
        }
        return Buffer.from(result.toString(16).padStart(modulusBytes.length * 2, "0"), "hex");
    }

    function safeRandomBytes(size) {
        if (!Number.isInteger(size) || size < 0 || size > 65536) throw new Error("Invalid randomBytes size");
        try {
            return runtime.randomBytes(size);
        } catch (_) {
            const out = new Uint8Array(size);
            for (let i = 0; i < size; i++) out[i] = Math.floor(Math.random() * 256);
            return out;
        }
    }

    const crypto = Object.freeze({
        md5(value) { return cryptoJs.MD5(typeof value === "string" ? value : words(value)).toString(); },
        randomBytes: safeRandomBytes,
        aesEncrypt(value, mode, key, iv) {
            const normalizedMode = String(mode || "").toLowerCase();
            const keyBytes = Buffer.from(key);
            const validMode = ["aes-128-cbc", "aes-128-ecb", "aes-256-cbc", "aes-256-ecb"].includes(normalizedMode);
            const expectedKeyLen = normalizedMode.startsWith("aes-256-") ? 32 : 16;
            if (!validMode || keyBytes.length !== expectedKeyLen) throw new Error("Unsupported AES options");
            const cbc = normalizedMode.endsWith("-cbc");
            if (cbc && Buffer.from(iv).length !== 16) throw new Error("Invalid AES IV");
            const ciphertext = cryptoJs.AES.encrypt(words(value), words(keyBytes), {
                mode: cbc ? cryptoJs.mode.CBC : cryptoJs.mode.ECB,
                iv: cbc ? words(iv) : undefined,
                padding: cryptoJs.pad.Pkcs7
            }).ciphertext;
            return Buffer.from(ciphertext.toString(), "hex");
        },
        rsaEncrypt
    });

    const zlib = Object.freeze({
        inflate(buf) { return Promise.resolve(Buffer.from(buf)); },
        deflate(buf) { return Promise.resolve(Buffer.from(buf)); }
    });

    function pairs(value, encode) {
        return Object.entries(value).flatMap(([key, entry]) =>
            (Array.isArray(entry) ? entry : [entry]).map(item => encode(key, item)));
    }

    const DEFAULT_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/69.0.3497.100 Safari/537.36";

    function request(url, options = {}, callback) {
        if (typeof options === "function") { callback = options; options = {}; }
        if (typeof callback !== "function") throw new TypeError("Expected a request callback");
        const blockedHeaders = new Set(["host", "connection", "content-length", "transfer-encoding", "proxy-authorization", "proxy-connection"]);
        const headers = {};
        if (options.headers && typeof options.headers === "object") {
            for (const [name, rawValue] of Object.entries(options.headers)) {
                if (rawValue == null || blockedHeaders.has(name.toLowerCase())) continue;
                const value = String(rawValue).replace(/[\r\n]+/g, " ").trim();
                if (value && /^[\t\x20-\x7e]+$/.test(value)) headers[name] = value;
            }
        }
        const setDefaultHeader = (name, value) => {
            if (!Object.keys(headers).some(key => key.toLowerCase() === name.toLowerCase())) headers[name] = value;
        };
        setDefaultHeader("User-Agent", DEFAULT_USER_AGENT);
        setDefaultHeader("Accept", "application/json");
        const method = String(options.method || "GET").toUpperCase();
        const isBinary = options.binary === true;
        let body = options.body;
        let bodyEncoding;
        if (method === "GET" || method === "HEAD") {
            body = undefined;
        } else if (options.formData) {
            const boundary = "meilox-" + Buffer.from(safeRandomBytes(16)).toString("hex");
            body = pairs(options.formData, (key, value) => {
                if (/[\r\n"\\]/.test(key) || !["string", "number", "boolean"].includes(typeof value)) throw new Error("Unsupported multipart field");
                return `--${boundary}\r\nContent-Disposition: form-data; name="${key}"\r\n\r\n${value}\r\n`;
            }).join("") + `--${boundary}--\r\n`;
            setDefaultHeader("Content-Type", "multipart/form-data; boundary=" + boundary);
        } else if (options.form) {
            body = pairs(options.form, (key, value) => encodeURIComponent(key) + "=" + encodeURIComponent(value ?? "")).join("&");
            setDefaultHeader("Content-Type", "application/x-www-form-urlencoded");
        } else if (options.json && typeof options.json === "object") {
            body = JSON.stringify(options.json);
            setDefaultHeader("Content-Type", "application/json");
        } else if (ArrayBuffer.isView(body) || body instanceof ArrayBuffer) {
            body = Buffer.from(body).toString("base64");
            bodyEncoding = "base64";
        } else if (typeof body === "object" && body !== null) {
            body = JSON.stringify(body);
            setDefaultHeader("Content-Type", "application/json");
        }
        const call = runtime.request({url: String(url), method,
            headers, body, bodyEncoding, timeout: options.timeout,
            responseEncoding: isBinary ? "base64" : undefined,
            includeFinalUrl: method === "GET" || method === "HEAD"});
        let aborted = false;
        const abort = () => { aborted = true; call.abort(); };
        abort.abort = abort;
        Object.defineProperty(abort, "aborted", {get: () => aborted});
        call.promise.then(response => {
            if (aborted) return;
            const responseHeaders = Object.fromEntries(Object.entries(response.headers ?? {})
                .map(([name, value]) => [name.toLowerCase(), value]));
            let payload;
            let raw;
            let byteCount = 0;
            if (isBinary) {
                payload = Buffer.from(response.bodyBase64 || "", "base64");
                raw = payload;
                byteCount = payload.length;
            } else {
                raw = typeof response.body === "string" ? response.body : "";
                byteCount = raw.length;
                payload = raw;
                const trimmed = raw.trim();
                if (trimmed && (trimmed[0] === "{" || trimmed[0] === "[" || trimmed[0] === "\"")) {
                    try { payload = JSON.parse(raw.replace(/^\uFEFF/, "")); } catch (_) {}
                }
            }
            const statusCode = response.status;
            const respObj = {
                statusCode,
                statusMessage: response.statusText ?? "",
                headers: responseHeaders,
                body: payload,
                raw,
                bytes: byteCount,
                url: response.finalUrl ?? String(url),
                finalUrl: response.finalUrl,
                ok: statusCode >= 200 && statusCode < 300,
            };
            callback(null, respObj, payload);
        }, error => { if (!aborted) callback(error, null, null); });
        return abort;
    }

    function capabilities(sources) {
        const properties = {};
        const rawQualities = {};
        for (const platform of platforms) {
            const source = sources?.[platform];
            if (source?.type != null && source.type !== "music") continue;
            if (!Array.isArray(source?.actions) || !source.actions.includes("musicUrl") || !Array.isArray(source.qualitys)) continue;
            const mapping = {};
            for (const q of source.qualitys) {
                const canonical = qualityAliases[String(q).toLowerCase()];
                if (canonical && !mapping[canonical]) mapping[canonical] = q;
            }
            const qualities = knownQualities.filter(quality => Boolean(mapping[quality]));
            if (qualities.length) {
                properties[platform] = qualities;
                rawQualities[platform] = mapping;
            }
        }
        if (!Object.keys(properties).length) throw new Error("Missing LX playback capability");
        return {properties, rawQualities};
    }

    function buildOfficialMusicInfo(raw) {
        if (!raw || typeof raw !== "object") return raw;
        const songId = raw.meta?.songId ?? raw.songmid ?? raw.songId ?? raw.id;
        const existingMeta = raw.meta && typeof raw.meta === "object" ? raw.meta : {};
        const qualitys = existingMeta.qualitys ?? raw.qualitys ?? raw.types ?? [];
        const _qualitys = existingMeta._qualitys ?? raw._qualitys ?? raw._types ?? {};
        const meta = {
            songId,
            albumName: raw.albumName ?? "",
            albumId: raw.albumId ?? "",
            picUrl: raw.img ?? "",
            qualitys,
            _qualitys,
            ...(raw.songId != null && raw.songId !== songId ? {id: raw.songId} : {}),
            ...(raw.strMediaMid ? {strMediaMid: raw.strMediaMid} : {}),
            ...(raw.albumMid ? {albumMid: raw.albumMid} : {}),
            ...(raw.hash ? {hash: raw.hash} : {}),
            ...(raw.copyrightId ? {copyrightId: raw.copyrightId} : {}),
            ...existingMeta,
        };
        return {
            id: raw.id ?? songId,
            ...raw,
            meta,
        };
    }

    async function resolveWithHandler(lx, handler, qualities, rawQualities, params) {
        const declared = qualities[params.platform];
        const candidates = Array.isArray(params.qualities) ? params.qualities : [params.quality];
        const requestedQuality = candidates.find(quality => Array.isArray(declared) && declared.includes(quality));
        if (!requestedQuality) return null;
        const scriptQuality = rawQualities[params.platform]?.[requestedQuality] || requestedQuality;
        const musicInfo = buildOfficialMusicInfo(params.musicInfo);
        const resolved = await handler.call(lx, {source: params.platform, action: "musicUrl", info: {musicInfo, type: scriptQuality}});
        const uri = typeof resolved === "string" ? resolved : (resolved && typeof resolved.url === "string" ? resolved.url : null);
        return typeof uri === "string" && uri.length <= 8192 ? {uri, requestedQuality} : null;
    }

    globalThis.__meiloxFormat = async ({source, operation, params, scriptName}) => {
        const tag = key => (source.match(new RegExp("^\\s*\\*?\\s*@" + key + "\\s+([^\\r\\n]+)", "m"))?.[1] || "").trim().slice(0, 128);
        const info = {name: tag("name") || scriptName || "LX", author: tag("author"), version: tag("version"),
            description: tag("description"), homepage: tag("homepage")};
        const scriptInfo = Object.freeze({...info, rawScript: source});
        let handler;
        let declaredSources;
        let ready;
        let inspectRequestedNetwork = false;
        const setup = new Promise(resolve => { ready = resolve; });
        const trackedRequest = (url, options, callback) => {
            if (operation === "inspect") inspectRequestedNetwork = true;
            return request(url, options, callback);
        };
        const lx = Object.freeze({
            env: "mobile", version: "2.0.0", EVENT_NAMES: events, currentScriptInfo: scriptInfo,
            async on(event, callback) {
                if (event !== events.request || typeof callback !== "function") throw new Error("Unsupported LX event");
                handler = callback;
                if (declaredSources) ready(declaredSources);
            },
            async send(event, payload) {
                if (event === events.updateAlert) return;
                if (event !== events.inited || declaredSources) throw new Error("Invalid LX initialization");
                declaredSources = capabilities(payload?.sources);
                if (handler) ready(declaredSources);
            },
            request: trackedRequest,
            utils: Object.freeze({buffer, crypto, zlib})
        });
        Object.defineProperty(globalThis, "lx", {value: lx});
        globalThis.window = globalThis;
        // Keeping the script in its own function avoids collisions with host globals and metadata.
        new Function(source).call(globalThis);
        if (operation === "inspect" && !declaredSources) {
            setTimeout(() => {
                if (!declaredSources && handler && inspectRequestedNetwork) {
                    const fallbackProps = Object.fromEntries(platforms.map(p => [p, [...knownQualities]]));
                    const fallbackRaw = Object.fromEntries(platforms.map(p => [p, Object.fromEntries(knownQualities.map(q => [q, q]))]));
                    declaredSources = {properties: fallbackProps, rawQualities: fallbackRaw};
                    ready(declaredSources);
                }
            }, 40);
        }
        const {properties: qualities, rawQualities} = await setup;
        globalThis.__meiloxFormatNext = async nextInput => {
            if (nextInput.operation === "inspect") return {...info, platforms: Object.keys(qualities), qualities};
            if (nextInput.operation !== "playback.resolve") return null;
            return resolveWithHandler(lx, handler, qualities, rawQualities, nextInput.params);
        };
        if (operation === "inspect") return {...info, platforms: Object.keys(qualities), qualities};
        if (operation !== "playback.resolve") return null;
        return resolveWithHandler(lx, handler, qualities, rawQualities, params);
    };
})();
