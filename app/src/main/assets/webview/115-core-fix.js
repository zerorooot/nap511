// 115 网页核心 UI 修复脚本（WebViewClients onPageFinished 注入文本）：
// 强撑高度解 vh 失效白屏 / overflow 强制可见 / 窄屏桌面适配 / 遮罩清除 /
// 弹窗容器高度塌陷行内展开 / 弹窗 z-index 提升；800ms×15 轮询确保修复持久生效。
// 高度值由 JS 运行时取 window.innerHeight 插值（pxHeight），无 Kotlin 侧变量。

(function() {
    function applyFix() {
        var styleId = '115-core-fix';
        var pxHeight = window.innerHeight + 'px';
        var style = document.getElementById(styleId);
        if (!style) {
            style = document.createElement('style');
            style.id = styleId;
            document.head.appendChild(style);
        }
        style.textContent = `
            /* 1. 强撑高度：解决 vh 失效导致的白屏 */
            html, body, #__next, [class*="h-screen"] {
                height: ${pxHeight} !important;
                min-height: ${pxHeight} !important;
            }
            body { display: block !important; overflow: auto !important; }
            /* 2. 强制显示：解决 overflow: hidden 导致的内容不可见 */
            #js_mainContent, .layout-main, .layout-content {
                overflow: auto !important;
                min-height: 100% !important;
            }
            /* 3. 桌面适配：防止窄屏下主分栏 UI 挤压错位 */
            .flex.relative.min-w-\[800px\] { min-width: 800px !important; }
            /* 4. 遮罩清除：隐藏全屏阻挡视线的加载指示器 */
            .v-modal, [class*="mask"], [class*="loading"] { display: none !important; pointer-events: none !important; }

            /* 5. 核心修复：解决弹窗容器高度塌陷为 0px 导致的内容全被 overflow-hidden 截断 */
            [class*="backdrop-blur"] > div:not([class*="border-0"]),
            .shadow-xl.flex.flex-col,
            div[class*="shadow-xl"][class*="flex-col"] {
                min-height: 420px !important;
                height: auto !important;
                max-height: calc(100vh - 60px) !important;
                overflow: visible !important;
                visibility: visible !important;
                opacity: 1 !important;
            }

            /* 6. 经典版弹窗层级提升与防遮挡 */
            .dialog-box, .upload-box, .offline-box, [id*="_warp"], [id*="window_"] {
                z-index: 1000000010 !important;
                display: block !important;
                visibility: visible !important;
                opacity: 1 !important;
            }
        `;

        // 动态 DOM 检查：若检测到弹窗内容容器高度仍为 0，直接以行内样式强行展开
        var modals = document.querySelectorAll('[class*="backdrop-blur"] > div:not([class*="border-0"]), .shadow-xl.flex.flex-col');
        for (var i = 0; i < modals.length; i++) {
            var m = modals[i];
            var r = m.getBoundingClientRect();
            if (r.height <= 10) {
                m.style.setProperty('min-height', '420px', 'important');
                m.style.setProperty('height', 'auto', 'important');
                m.style.setProperty('overflow', 'visible', 'important');
                m.style.setProperty('opacity', '1', 'important');
                m.style.setProperty('visibility', 'visible', 'important');
            }
        }
    }

    window.__applyCoreFix = applyFix;
    applyFix();
    // 115 页面会多次重绘，采用轮询确保修复持久生效
    var count = 0;
    var itv = setInterval(function() {
        applyFix();
        if(++count > 15) clearInterval(itv);
    }, 800);
})();
