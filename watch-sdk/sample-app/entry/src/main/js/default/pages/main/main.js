var bridgeModule = require('../../common/bridge.js');

export default {
    data: {
        status: 'Connecting...',
        lastMessage: 'Waiting for phone',
        counter: 0,
        bridge: null
    },
    onInit: function () {
        var self = this;
        self.bridge = bridgeModule.createBridge({
            onLog: function (msg) {
                self.status = msg;
            }
        });
        self.bridge.onMessage(function (raw, parsed) {
            if (parsed && parsed.cmd) {
                self.lastMessage = 'cmd: ' + parsed.cmd;
            } else {
                self.lastMessage = raw.slice(0, 64);
            }
        });
    },
    onShow: function () {
        var self = this;
        if (!self.bridge) return;
        self.bridge.init({
            onSuccess: function () {
                self.status = 'Ready';
            },
            onFailure: function () {
                self.status = 'Init failed';
            }
        });
    },
    onDestroy: function () {
        if (this.bridge) {
            this.bridge.destroy();
        }
    },
    onPing: function () {
        var self = this;
        if (!self.bridge) return;
        self.status = 'Pinging...';
        self.bridge.ping({
            onSuccess: function () {
                self.status = 'Ping OK';
            },
            onFailure: function () {
                self.status = 'Ping failed';
            }
        });
    },
    onHello: function () {
        var self = this;
        if (!self.bridge) return;
        self.counter += 1;
        self.bridge.send(
            {
                cmd: 'hello',
                count: self.counter,
                ts: Date.now()
            },
            {
                onSuccess: function () {
                    self.status = 'Sent #' + self.counter;
                },
                onFailure: function () {
                    self.status = 'Send failed';
                }
            }
        );
    }
};
