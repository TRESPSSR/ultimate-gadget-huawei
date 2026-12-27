// Pure ES5 geospatial & celestial math for HarmonyOS Lite Wearable (JerryScript-safe).
var DEG2RAD = Math.PI / 180.0;
var RAD2DEG = 180.0 / Math.PI;
var EARTH_R = 6371008.8;
var WGS84_A = 6378137.0;
var WGS84_E2 = 0.00669438;
var K0 = 0.9996;
var LAT_BANDS = 'CDEFGHJKLMNPQRSTUVWX';
var SET_COL = 'AJSAJS';
var SET_ROW = 'AFAFAF';
var MGRS_COL = 'ABCDEFGHJKLMNPQRSTUVWXYZ';
var MGRS_ROW = 'ABCDEFGHJKLMNPQRSTUV';

function pad(n, len) {
    var s = String(Math.floor(Math.abs(n)));
    while (s.length < len) s = '0' + s;
    return s;
}

function wrapLon(lon) {
    var x = lon;
    while (x < -180) x += 360;
    while (x >= 180) x -= 360;
    return x;
}

function toUtm(lat, lon) {
    var clat = Math.max(-80, Math.min(84, lat));
    var ltemp = wrapLon(lon);
    var lrad = clat * DEG2RAD;
    var orad = ltemp * DEG2RAD;
    var zone = Math.floor((ltemp + 180) / 6) + 1;
    if (clat >= 56 && clat < 64 && ltemp >= 3 && ltemp < 12) zone = 32;
    else if (clat >= 72 && clat < 84) {
        if (ltemp >= 0 && ltemp < 9) zone = 31;
        else if (ltemp >= 9 && ltemp < 21) zone = 33;
        else if (ltemp >= 21 && ltemp < 33) zone = 35;
        else if (ltemp >= 33 && ltemp < 42) zone = 37;
    }
    var origin = ((zone - 1) * 6 - 180 + 3) * DEG2RAD;
    var ep2 = WGS84_E2 / (1 - WGS84_E2);
    var s = Math.sin(lrad);
    var c = Math.cos(lrad);
    var t = Math.tan(lrad);
    var N = WGS84_A / Math.sqrt(1 - WGS84_E2 * s * s);
    var T = t * t;
    var C = ep2 * c * c;
    var A = c * (orad - origin);
    var e2 = WGS84_E2;
    var e4 = e2 * e2;
    var e6 = e4 * e2;
    var M = WGS84_A * (
        (1 - e2 / 4 - 3 * e4 / 64 - 5 * e6 / 256) * lrad
        - (3 * e2 / 8 + 3 * e4 / 32 + 45 * e6 / 1024) * Math.sin(2 * lrad)
        + (15 * e4 / 256 + 45 * e6 / 1024) * Math.sin(4 * lrad)
        - (35 * e6 / 3072) * Math.sin(6 * lrad)
    );
    var easting = K0 * N * (A + (1 - T + C) * A * A * A / 6 + (5 - 18 * T + T * T + 72 * C - 58 * ep2) * Math.pow(A, 5) / 120) + 500000;
    var northing = K0 * (M + N * t * (A * A / 2 + (5 - T + 9 * C + 4 * C * C) * Math.pow(A, 4) / 24 + (61 - 58 * T + T * T + 600 * C - 330 * ep2) * Math.pow(A, 6) / 720));
    if (clat < 0) northing += 10000000;
    var bIdx = Math.max(0, Math.min(LAT_BANDS.length - 1, Math.floor((clat + 80) / 8)));
    return {
        zone: zone,
        band: LAT_BANDS.charAt(bIdx),
        easting: easting,
        northing: northing,
        text: zone + LAT_BANDS.charAt(bIdx) + ' ' + pad(easting, 6) + ' ' + pad(northing, 7)
    };
}

function toMgrs(lat, lon, precision) {
    var p = precision || 4;
    var utm = toUtm(lat, lon);
    var setIdx = (utm.zone - 1) % 6;
    var colOrigin = MGRS_COL.indexOf(SET_COL.charAt(setIdx));
    var rowOrigin = MGRS_ROW.indexOf(SET_ROW.charAt(setIdx));
    var colIdx = (colOrigin + Math.floor(utm.easting / 100000) - 1 + MGRS_COL.length) % MGRS_COL.length;
    var rowIdx = (rowOrigin + Math.floor((utm.northing % 2000000) / 100000)) % MGRS_ROW.length;
    var e = pad(Math.floor(utm.easting % 100000), 5).slice(0, p);
    var n = pad(Math.floor(utm.northing % 100000), 5).slice(0, p);
    return pad(utm.zone, 2) + utm.band + ' ' + MGRS_COL.charAt(colIdx) + MGRS_ROW.charAt(rowIdx) + ' ' + e + ' ' + n;
}

function distanceMeters(lat1, lon1, lat2, lon2) {
    var p1 = lat1 * DEG2RAD;
    var p2 = lat2 * DEG2RAD;
    var dp = (lat2 - lat1) * DEG2RAD;
    var dl = (lon2 - lon1) * DEG2RAD;
    var s1 = Math.sin(dp / 2);
    var s2 = Math.sin(dl / 2);
    var a = s1 * s1 + Math.cos(p1) * Math.cos(p2) * s2 * s2;
    if (a > 1) a = 1;
    if (a < 0) a = 0;
    return EARTH_R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

function bearingDeg(lat1, lon1, lat2, lon2) {
    var p1 = lat1 * DEG2RAD;
    var p2 = lat2 * DEG2RAD;
    var dl = (lon2 - lon1) * DEG2RAD;
    var y = Math.sin(dl) * Math.cos(p2);
    var x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
    return (Math.atan2(y, x) * RAD2DEG + 360) % 360;
}

function cardinal(deg) {
    var dirs = ['N', 'NE', 'E', 'SE', 'S', 'SW', 'W', 'NW'];
    var idx = Math.round(((deg % 360) + 360) % 360 / 45) % 8;
    return dirs[idx];
}

function formatDist(m) {
    if (m >= 1000) return (m / 1000).toFixed(2) + ' km';
    return Math.round(m) + ' m';
}

function formatUtcOffsetHour(utcHour, tzOffsetMin) {
    var totalMin = Math.round(utcHour * 60) - tzOffsetMin;
    while (totalMin < 0) totalMin += 1440;
    totalMin = totalMin % 1440;
    return pad(Math.floor(totalMin / 60), 2) + ':' + pad(totalMin % 60, 2);
}

function calcSunEvent(lat, lon, dayOfYear, zenithDeg, isRise) {
    var lngHour = lon / 15.0;
    var t = dayOfYear + ((isRise ? 6 : 18) - lngHour) / 24.0;
    var M = (0.9856 * t) - 3.289;
    var L = M + (1.916 * Math.sin(M * DEG2RAD)) + (0.020 * Math.sin(2 * M * DEG2RAD)) + 282.634;
    L = ((L % 360) + 360) % 360;
    var RA = Math.atan(0.91764 * Math.tan(L * DEG2RAD)) * RAD2DEG;
    RA = ((RA % 360) + 360) % 360;
    RA = (RA + (Math.floor(L / 90) * 90 - Math.floor(RA / 90) * 90)) / 15.0;
    var sinDec = 0.39782 * Math.sin(L * DEG2RAD);
    var cosDec = Math.cos(Math.asin(sinDec));
    var cosH = (Math.cos(zenithDeg * DEG2RAD) - (sinDec * Math.sin(lat * DEG2RAD))) / (cosDec * Math.cos(lat * DEG2RAD));
    if (cosH > 1 || cosH < -1) return null;
    var H = (isRise ? (360 - Math.acos(cosH) * RAD2DEG) : (Math.acos(cosH) * RAD2DEG)) / 15.0;
    var T = H + RA - (0.06571 * t) - 6.622;
    var UT = ((T - lngHour) % 24 + 24) % 24;
    return UT;
}

function sunMoonInfo(lat, lon, now) {
    var d = now || new Date();
    var start = new Date(d.getUTCFullYear(), 0, 0);
    var doy = Math.floor((d.getTime() - start.getTime()) / 86400000);
    var tz = d.getTimezoneOffset();
    var rise = calcSunEvent(lat, lon, doy, 90.833, true);
    var set = calcSunEvent(lat, lon, doy, 90.833, false);
    var dawn = calcSunEvent(lat, lon, doy, 96.0, true);
    // Synodic moon phase from known new moon epoch (2000-01-06 18:14 UTC)
    var daysSince = (d.getTime() / 86400000) - 10962.76;
    var phase = ((daysSince % 29.53058867) + 29.53058867) % 29.53058867 / 29.53058867;
    var illum = Math.round((1 - Math.cos(phase * 2 * Math.PI)) * 50);
    var phaseName = 'New';
    if (phase < 0.06 || phase > 0.94) phaseName = 'New';
    else if (phase < 0.22) phaseName = 'Wax Cres';
    else if (phase < 0.28) phaseName = '1st Qtr';
    else if (phase < 0.44) phaseName = 'Wax Gib';
    else if (phase < 0.56) phaseName = 'Full';
    else if (phase < 0.72) phaseName = 'Wan Gib';
    else if (phase < 0.78) phaseName = 'Last Qtr';
    else phaseName = 'Wan Cres';
    return {
        sunrise: rise !== null ? formatUtcOffsetHour(rise, tz) : '--:--',
        sunset: set !== null ? formatUtcOffsetHour(set, tz) : '--:--',
        dawn: dawn !== null ? formatUtcOffsetHour(dawn, tz) : '--:--',
        moon: phaseName + ' ' + illum + '%'
    };
}

function latLonToMercator(lat, lon, zoom) {
    var clat = Math.max(-85.0511, Math.min(85.0511, lat));
    var scale = Math.pow(2, zoom) * 256;
    var x = (wrapLon(lon) + 180) / 360 * scale;
    var lr = clat * DEG2RAD;
    var y = (1 - Math.log(Math.tan(lr) + 1 / Math.cos(lr)) / Math.PI) / 2 * scale;
    return { x: x, y: y };
}

function projectPoint(lat, lon, brgDeg, distM) {
    var delta = distM / EARTH_R;
    var theta = brgDeg * DEG2RAD;
    var phi1 = lat * DEG2RAD;
    var lam1 = lon * DEG2RAD;
    var sinP2 = Math.sin(phi1) * Math.cos(delta) + Math.cos(phi1) * Math.sin(delta) * Math.cos(theta);
    if (sinP2 > 1) sinP2 = 1;
    if (sinP2 < -1) sinP2 = -1;
    var phi2 = Math.asin(sinP2);
    var y = Math.sin(theta) * Math.sin(delta) * Math.cos(phi1);
    var x = Math.cos(delta) - Math.sin(phi1) * sinP2;
    var lam2 = lam1 + Math.atan2(y, x);
    return {
        lat: phi2 * RAD2DEG,
        lon: wrapLon(lam2 * RAD2DEG)
    };
}

function degToMils(deg) {
    var norm = ((deg % 360) + 360) % 360;
    return Math.round(norm * 6400 / 360) % 6400;
}

export default {
    toUtm: toUtm,
    toMgrs: toMgrs,
    distanceMeters: distanceMeters,
    bearingDeg: bearingDeg,
    projectPoint: projectPoint,
    degToMils: degToMils,
    cardinal: cardinal,
    formatDist: formatDist,
    sunMoonInfo: sunMoonInfo,
    latLonToMercator: latLonToMercator,
    pad: pad
};
