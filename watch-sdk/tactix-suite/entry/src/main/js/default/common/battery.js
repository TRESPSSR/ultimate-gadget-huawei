// Pure ES5 battery-life estimator calibrated to Huawei Watch GT 5 Pro (524 mAh AMOLED).
// Matches Android TactixBatteryEstimator.kt constants identically.
var CAPACITY_MAH = 524.0;
var BASE_IDLE_MA = 1.5;
var OPTICAL_SENSORS_MA = 1.2;
var BT_NORMAL_MA = 0.8;
var BT_STEALTH_MA = 0.1;
var LIFT_WAKE_MA = 0.6;
var GPS_OFF_MA = 0.0;
var GPS_ONESHOT_MA = 1.8;
var GPS_CONT_MA = 15.0;
var SCREEN_DAY_MA = 1.0;
var SCREEN_NVG_MA = 0.35;
var TORCH_DRAW_MA = [0.0, 15.0, 35.0, 75.0, 110.0];

function formatDuration(hours) {
    if (hours <= 0 || !isFinite(hours)) return '--';
    if (hours >= 48) {
        var days = hours / 24.0;
        return '~' + days.toFixed(1) + 'd';
    }
    if (hours >= 10) {
        return '~' + Math.round(hours) + 'h';
    }
    return '~' + hours.toFixed(1) + 'h';
}

function estimate(pct, opts) {
    var o = opts || {};
    var clampedPct = (typeof pct === 'number' && pct >= 0) ? Math.min(100, Math.max(0, pct)) : 100;
    var nvg = !!o.nvg;
    var stealth = !!o.stealth;
    var sensorsOff = !!o.sensorsOff || nvg || stealth;
    var btOff = !!o.btOff;
    var gpsMode = o.gpsMode || 'oneshot';
    var torchIdx = Math.max(0, Math.min(TORCH_DRAW_MA.length - 1, o.torchLevel || 0));

    var draw = BASE_IDLE_MA;
    if (!sensorsOff) draw += OPTICAL_SENSORS_MA;
    if (btOff) draw += 0.0;
    else if (stealth) draw += BT_STEALTH_MA;
    else draw += BT_NORMAL_MA;
    if (!nvg && !stealth) draw += LIFT_WAKE_MA;

    if (gpsMode === 'cont') draw += GPS_CONT_MA;
    else if (gpsMode === 'oneshot') draw += GPS_ONESHOT_MA;
    else draw += GPS_OFF_MA;

    draw += nvg ? SCREEN_NVG_MA : SCREEN_DAY_MA;
    draw += TORCH_DRAW_MA[torchIdx];

    var remainingMah = CAPACITY_MAH * (clampedPct / 100.0);
    var hours = draw > 0 ? (remainingMah / draw) : 0;
    var days = hours / 24.0;
    var suffix = torchIdx > 0 ? ' TORCH' : '';
    var shortText = formatDuration(hours) + suffix;
    var detailText = shortText + ' (' + Math.round(hours) + 'h) @ ' + draw.toFixed(1) + 'mA';

    return {
        drawMa: Math.round(draw * 10) / 10,
        hours: Math.round(hours * 10) / 10,
        days: Math.round(days * 10) / 10,
        shortText: shortText,
        detailText: detailText
    };
}

function recordAndCalcObserved(pct, charging, nowMs, storeRef, cb) {
    if (typeof pct !== 'number' || pct < 0 || !storeRef || !storeRef.loadBatt) {
        if (cb) cb(null);
        return;
    }
    storeRef.loadBatt(function (b) {
        var base = b || {};
        var reset = charging || typeof base.pct !== 'number' || typeof base.ts !== 'number' || pct > base.pct + 1;
        if (reset) {
            storeRef.saveBatt({ ts: nowMs, pct: pct });
            if (cb) cb(null);
            return;
        }
        var drop = base.pct - pct;
        var elapsedHr = (nowMs - base.ts) / 3600000.0;
        if (drop >= 2 && elapsedHr >= 0.25) {
            var rate = drop / elapsedHr;
            var remHours = rate > 0.01 ? (pct / rate) : 0;
            if (cb) {
                cb({
                    pctPerHr: Math.round(rate * 100) / 100,
                    hours: Math.round(remHours * 10) / 10,
                    text: formatDuration(remHours) + ' obs (' + rate.toFixed(2) + '%/h)'
                });
            }
            return;
        }
        if (cb) cb(null);
    });
}

export default {
    CAPACITY_MAH: CAPACITY_MAH,
    TORCH_DRAW_MA: TORCH_DRAW_MA,
    estimate: estimate,
    formatDuration: formatDuration,
    recordAndCalcObserved: recordAndCalcObserved
};
