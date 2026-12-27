/**
 * UltimateGadget Lite Wearable P2P Bridge (Huawei Wear Engine, service 0x34).
 *
 * Compatible with Huawei Watch GT 5 Pro (HarmonyOS 5/6 Lite Wearable, JerryScript).
 * Uses `requireModule('@system.wearengine')` (do NOT use ES `import` on Lite Wearable)
 * with a FeatureAbility fallback for older SDKs.
 *
 * Keep JSON messages <= 1000 UTF-8 bytes. Wait for a splash page transition
 * (`pages/index` -> `router.replace('pages/main/main')`) before calling `init()`.
 */

var DEFAULT_PHONE_PACKAGE = 'nodomain.freeyourgadget.gadgetbridge';
// Matches UltimateGadget's default HuaweiCustomAppRegistry.DEFAULT_PHONE_FINGERPRINT
var DEFAULT_PHONE_FINGERPRINT = 'CA612C488CBB19EE1601EAFFFE084ED6AC674AF264A861D9101CF1A3A191693E';
var MAX_PAYLOAD_BYTES = 1000;

function loadWearEngine() {
    try {
        if (typeof requireModule === 'function') {
            var we = requireModule('@system.wearengine');
            if (we) {
                return we;
            }
        }
    } catch (e) {
        // Ignore and try fallback below.
    }
    try {
        if (typeof globalThis !== 'undefined' && globalThis.system && globalThis.system.wearengine) {
            return globalThis.system.wearengine;
        }
    } catch (e2) {
        // Ignore.
    }
    return null;
}

function utf8ByteLength(str) {
    var total = 0;
    for (var i = 0; i < str.length; i++) {
        var code = str.charCodeAt(i);
        if (code < 0x80) {
            total += 1;
        } else if (code < 0x800) {
            total += 2;
        } else if (code >= 0xD800 && code <= 0xDBFF) {
            total += 4;
            i += 1;
        } else {
            total += 3;
        }
    }
    return total;
}

function createBridge(options) {
    var opts = options || {};
    var phonePackage = opts.phonePackage || DEFAULT_PHONE_PACKAGE;
    var phoneFingerprint = opts.phoneFingerprint || DEFAULT_PHONE_FINGERPRINT;
    var wearEngine = loadWearEngine();
    var p2pClient = null;
    var messageHandler = null;
    var initialized = false;

    function log(msg) {
        if (typeof opts.onLog === 'function') {
            opts.onLog(msg);
        }
    }

    function ensureClient() {
        if (p2pClient) {
            return p2pClient;
        }
        if (wearEngine && typeof wearEngine.P2pClient === 'function') {
            p2pClient = new wearEngine.P2pClient();
            p2pClient.setPeerPkgName(phonePackage);
            p2pClient.setPeerFingerPrint(phoneFingerprint);
            return p2pClient;
        }
        if (typeof FeatureAbility !== 'undefined' && FeatureAbility.callAbility) {
            // Minimal shim for environments exposing only FeatureAbility.
            p2pClient = {
                _fallback: true,
                ping: function (cb) {
                    FeatureAbility.callAbility({
                        bundleName: phonePackage,
                        abilityName: 'WearEnginePing',
                        messageCode: 1,
                        data: {}
                    }).then(function (res) {
                        if (cb && cb.onSuccess) cb.onSuccess(res);
                    }).catch(function (err) {
                        if (cb && cb.onFailure) cb.onFailure(err);
                    });
                },
                send: function (builder, cb) {
                    FeatureAbility.callAbility({
                        bundleName: phonePackage,
                        abilityName: 'WearEngineSend',
                        messageCode: 2,
                        data: { message: builder.message }
                    }).then(function (res) {
                        if (cb && cb.onSuccess) cb.onSuccess(res);
                    }).catch(function (err) {
                        if (cb && cb.onFailure) cb.onFailure(err);
                    });
                },
                registerReceiver: function (cb) {
                    if (cb && cb.onSuccess) cb.onSuccess();
                },
                unregisterReceiver: function () {}
            };
            return p2pClient;
        }
        return null;
    }

    function init(callback) {
        var client = ensureClient();
        if (!client) {
            log('WearEngine module unavailable');
            if (callback && callback.onFailure) callback.onFailure('wearengine_unavailable');
            return;
        }
        if (initialized) {
            if (callback && callback.onSuccess) callback.onSuccess();
            return;
        }
        try {
            client.registerReceiver({
                onSuccess: function () {
                    initialized = true;
                    log('P2P receiver registered');
                    if (callback && callback.onSuccess) callback.onSuccess();
                },
                onFailure: function (err) {
                    log('Receiver registration failed');
                    if (callback && callback.onFailure) callback.onFailure(err);
                },
                onReceiveMessage: function (data) {
                    var raw = '';
                    if (typeof data === 'string') {
                        raw = data;
                    } else if (data && typeof data.data === 'string') {
                        raw = data.data;
                    } else if (data && data.message) {
                        raw = String(data.message);
                    }
                    var parsed = null;
                    try {
                        parsed = JSON.parse(raw);
                    } catch (e) {
                        parsed = null;
                    }
                    if (typeof messageHandler === 'function') {
                        messageHandler(raw, parsed);
                    }
                }
            });
        } catch (e) {
            log('registerReceiver exception');
            if (callback && callback.onFailure) callback.onFailure(e);
        }
    }

    function onMessage(fn) {
        messageHandler = fn;
    }

    function ping(callback) {
        var client = ensureClient();
        if (!client) {
            if (callback && callback.onFailure) callback.onFailure('wearengine_unavailable');
            return;
        }
        client.ping({
            onSuccess: function () {
                log('Ping OK');
                if (callback && callback.onSuccess) callback.onSuccess();
            },
            onFailure: function (err) {
                log('Ping failed');
                if (callback && callback.onFailure) callback.onFailure(err);
            },
            onPingResult: function (res) {
                if (callback && callback.onResult) callback.onResult(res);
            }
        });
    }

    function send(payload, callback) {
        var client = ensureClient();
        if (!client) {
            if (callback && callback.onFailure) callback.onFailure('wearengine_unavailable');
            return;
        }
        var text = typeof payload === 'string' ? payload : JSON.stringify(payload);
        var byteLen = utf8ByteLength(text);
        if (byteLen > MAX_PAYLOAD_BYTES) {
            log('Payload exceeds 1000 bytes: ' + byteLen);
            if (callback && callback.onFailure) callback.onFailure('payload_too_large');
            return;
        }
        var builder;
        if (wearEngine && typeof wearEngine.Builder === 'function') {
            builder = new wearEngine.Builder();
            builder.setDescription(text);
        } else {
            builder = { message: text };
        }
        client.send(builder, {
            onSuccess: function () {
                if (callback && callback.onSuccess) callback.onSuccess();
            },
            onFailure: function (err) {
                if (callback && callback.onFailure) callback.onFailure(err);
            },
            onSendResult: function (code) {
                if (callback && callback.onResult) callback.onResult(code);
            }
        });
    }

    function destroy() {
        if (p2pClient && initialized) {
            try {
                p2pClient.unregisterReceiver({
                    onSuccess: function () {}
                });
            } catch (e) {
                // Ignore during teardown.
            }
            initialized = false;
        }
    }

    return {
        init: init,
        ping: ping,
        send: send,
        onMessage: onMessage,
        destroy: destroy,
        utf8ByteLength: utf8ByteLength,
        maxPayloadBytes: MAX_PAYLOAD_BYTES
    };
}

module.exports = {
    createBridge: createBridge,
    DEFAULT_PHONE_PACKAGE: DEFAULT_PHONE_PACKAGE,
    DEFAULT_PHONE_FINGERPRINT: DEFAULT_PHONE_FINGERPRINT,
    MAX_PAYLOAD_BYTES: MAX_PAYLOAD_BYTES
};
