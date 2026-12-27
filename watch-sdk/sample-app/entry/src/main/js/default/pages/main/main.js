import bridge from '../../common/bridge.js';

export default {
    data: {
        status: 'Connecting...',
        lastMessage: 'Waiting for phone',
        counter: 0
    },
    onInit: function () {
        var self = this;
        bridge.listen(function (parsed, raw) {
            if (parsed && parsed.cmd) {
                self.lastMessage = 'cmd: ' + parsed.cmd;
            } else if (parsed && parsed.t) {
                self.lastMessage = 't: ' + parsed.t;
            } else {
                self.lastMessage = String(raw || '').slice(0, 64);
            }
        });
    },
    onShow: function () {
        var self = this;
        bridge.start(function (err) {
            self.status = err ? ('Err: ' + err) : 'Ready';
        });
    },
    onPing: function () {
        var self = this;
        self.status = 'Sending...';
        bridge.send({ t: 'ping', ts: Date.now() }, function (ok, err) {
            self.status = ok ? 'Ping OK' : ('Fail: ' + (err || ''));
        });
    },
    onHello: function () {
        var self = this;
        self.counter += 1;
        bridge.send({ t: 'hello', count: self.counter, ts: Date.now() }, function (ok, err) {
            self.status = ok ? ('Sent #' + self.counter) : ('Fail: ' + (err || ''));
        });
    }
};
