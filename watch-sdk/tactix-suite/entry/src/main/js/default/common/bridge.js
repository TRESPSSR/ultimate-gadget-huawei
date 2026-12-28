/**
 * UltimateGadget Lite Wearable P2P Bridge (Huawei Wear Engine, service 0x34).
 *
 * Verified against HarmonyOS / OpenHarmony API 6-9 Lite Wearable (JerryScript):
 *  - '@system.wearengine' is NOT bundled in OpenHarmony's compiler; load it at runtime via requireModule().
 *  - Call setPackageName / setFingerprint before subscribeMsg / sendMsg.
 *  - Open a plain splash page (pages/index/index) and call router.replace() before calling start().
 *  - Keep JSON messages <= 1000 UTF-8 bytes; use P2P type-7 files for map tiles & larger payloads.
 */

var DEFAULT_PHONE_PACKAGE = 'com.qtekfun.ultimategadget.play';
// Matches UltimateGadget's HuaweiCustomAppRegistry.DEFAULT_PHONE_FINGERPRINT
var DEFAULT_PHONE_FINGERPRINT = 'CA612C488CBB19EE1601EAFFFE084ED6AC674AF264A861D9101CF1A3A191693E';
var STEP_DELAY = 60;
var MAX_PAYLOAD_BYTES = 1000;

var phonePackage = DEFAULT_PHONE_PACKAGE;
var phoneFingerprint = DEFAULT_PHONE_FINGERPRINT;
var wearengine = null;
var api = null;
var ready = false;
var starting = false;
var failed = false;
var stealth = false;
var msgListener = null;
var fileListener = null;
var queue = [];
var startWaiters = [];

function noop() {}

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

function receive(data) {
    if (!data || data.isRegister) {
        return;
    }
    if (data.isFileType) {
        if (fileListener) {
            fileListener(data);
        }
        return;
    }
    if (!msgListener) {
        return;
    }
    var raw = typeof data === 'string' ? data : (data.message || '');
    var parsed = null;
    try {
        parsed = JSON.parse(raw);
    } catch (e) {
        parsed = null;
    }
    if (stealth && (!parsed || parsed.t !== 'tactix_kill_switch')) {
        return;
    }
    msgListener(parsed, raw);
}

function later(fn) {
    setTimeout(fn, STEP_DELAY);
}

function deliver(item) {
    try {
        var text = typeof item.message === 'string' ? item.message : JSON.stringify(item.message);
        if (utf8ByteLength(text) > MAX_PAYLOAD_BYTES) {
            if (item.done) item.done(false, 'payload too large');
            return;
        }
        api.sendMsg({
            deviceId: 'remote',
            bundleName: phonePackage,
            abilityName: '',
            message: text,
            success: function () {
                if (item.done) item.done(true, '');
            },
            fail: function (data, code) {
                if (item.done) item.done(false, String(code || data || 'send fail'));
            }
        });
    } catch (e) {
        if (item.done) item.done(false, String(e));
    }
}

function notifyStartWaiters(problem) {
    var waiters = startWaiters;
    startWaiters = [];
    for (var i = 0; i < waiters.length; i++) {
        if (waiters[i]) waiters[i](problem);
    }
}

function giveUp(report, problem) {
    starting = false;
    failed = true;
    var pending = queue;
    queue = [];
    for (var i = 0; i < pending.length; i++) {
        if (pending[i].done) pending[i].done(false, problem);
    }
    notifyStartWaiters(problem);
    if (report && startWaiters.length === 0) {
        // already notified if report was queued; keep direct report fallback below if not queued
    }
}

function configure(opts) {
    if (!opts) return;
    if (opts.phonePackage) phonePackage = opts.phonePackage;
    if (opts.phoneFingerprint) phoneFingerprint = opts.phoneFingerprint;
}

function start(report) {
    report = report || noop;
    if (stealth) {
        ready = false;
        starting = false;
        notifyStartWaiters('stealth');
        report('stealth');
        return;
    }
    if (ready) {
        report('');
        return;
    }
    startWaiters.push(report);
    if (starting) {
        return;
    }
    starting = true;
    failed = false;

    later(function () {
        try {
            wearengine = typeof requireModule === 'function' ? requireModule('@system.wearengine') : null;
        } catch (e) {
            wearengine = null;
        }
        var version = 0;
        if (wearengine && wearengine.getWearEngineVersion) {
            try {
                wearengine.getWearEngineVersion({
                    sdkVersion: '3',
                    complete: function (text) {
                        var parts = String(text || '').split('.');
                        version = parseInt(parts[parts.length - 1], 10) || 0;
                    }
                });
            } catch (e2) {
                // Keep version = 0 fallback.
            }
        }
        later(function () {
            if (wearengine && wearengine.setPackageName) {
                try {
                    wearengine.setPackageName({ appName: phonePackage, complete: noop, fail: noop });
                    wearengine.setFingerprint({ appName: phonePackage, appCert: phoneFingerprint, complete: noop, fail: noop });
                } catch (e3) {
                    notifyStartWaiters('pkg err');
                }
            }
            later(function () {
                if (stealth || !starting) {
                    return;
                }
                api = version >= 401 && wearengine ? wearengine : (typeof FeatureAbility !== 'undefined' ? FeatureAbility : wearengine);
                if (!api || !api.subscribeMsg) {
                    giveUp(null, 'no P2P API');
                    return;
                }
                try {
                    api.subscribeMsg({
                        success: receive,
                        fail: function () {
                            notifyStartWaiters('sub fail');
                        }
                    });
                } catch (e4) {
                    giveUp(null, 'sub err');
                    return;
                }
                ready = true;
                starting = false;
                var pending = queue;
                queue = [];
                for (var i = 0; i < pending.length; i++) {
                    deliver(pending[i]);
                }
                notifyStartWaiters('');
            });
        });
    });
}

function stop() {
    msgListener = null;
    fileListener = null;
    ready = false;
    starting = false;
    startWaiters = [];
    if (api && api.unsubscribeMsg) {
        try {
            api.unsubscribeMsg();
        } catch (e) {}
    }
}

function setStealth(on) {
    stealth = !!on;
    if (stealth) {
        ready = false;
        starting = false;
        notifyStartWaiters('stealth');
        var pending = queue;
        queue = [];
        for (var i = 0; i < pending.length; i++) {
            if (pending[i].done) pending[i].done(false, 'stealth');
        }
    }
}

function isStealth() {
    return stealth;
}

function send(message, done) {
    if (stealth) {
        if (done) done(false, 'stealth');
        return;
    }
    if (ready) {
        deliver({ message: message, done: done });
    } else if (failed) {
        if (done) done(false, 'not ready');
    } else {
        queue.push({ message: message, done: done });
        if (!starting) {
            start();
        }
    }
}

function isReady() {
    return ready && !stealth;
}

export default {
    configure: configure,
    start: start,
    stop: stop,
    isReady: isReady,
    setStealth: setStealth,
    isStealth: isStealth,
    listen: function (fn) { msgListener = fn; },
    listenFile: function (fn) { fileListener = fn; },
    send: send,
    DEFAULT_PHONE_PACKAGE: DEFAULT_PHONE_PACKAGE,
    DEFAULT_PHONE_FINGERPRINT: DEFAULT_PHONE_FINGERPRINT,
    MAX_PAYLOAD_BYTES: MAX_PAYLOAD_BYTES
};
