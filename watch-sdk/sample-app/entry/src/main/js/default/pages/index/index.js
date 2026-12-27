var router = requireModule('@system.router');

export default {
    data: {
        timer: null
    },
    onShow: function () {
        var self = this;
        // Delay navigation slightly so Lite Wearable finishes launching before opening Wear Engine.
        self.timer = setTimeout(function () {
            router.replace({
                uri: 'pages/main/main'
            });
        }, 400);
    },
    onHide: function () {
        if (this.timer) {
            clearTimeout(this.timer);
            this.timer = null;
        }
    }
};
