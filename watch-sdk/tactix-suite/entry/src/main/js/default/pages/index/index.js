import router from '@system.router';

export default {
    data: {},
    onShow: function () {
        setTimeout(function () {
            router.replace({ uri: 'pages/main/main' });
        }, 400);
    }
};
