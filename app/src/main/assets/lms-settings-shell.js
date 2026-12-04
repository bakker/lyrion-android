/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * Dresses LMS's own settings pages (served with the Material Skin plugin's look) so they match the
 * app, the same way lms-material wraps them in its settings dialog. Ported from lms-material's
 * iframe-dialog.js (Copyright (c) 2018-2026 Craig Drummond, MIT license).
 *
 * The app runs this after every page load as lyrionSettingsShell({...}).
 */
window.lyrionSettingsShell = function (opts) {
    var doc = document;
    var root = doc.documentElement;
    var body = doc.body;
    if (!root || !body) return;

    function byClass(elem, tagName, clazz) {
        var elems = elem.getElementsByTagName(tagName);
        var re = new RegExp("(^|\\s)" + clazz.replace(/\-/g, "\\-") + "(\\s|$)");
        var found = [];
        for (var i = 0; i < elems.length; i++) {
            if (re.test(elems[i].className)) found.push(elems[i]);
        }
        return found;
    }

    // lms-material's theme and colours: the page picks its theme from this key while loading.
    try { localStorage.setItem("lms-material::theme", opts.dark ? "dark" : "light"); } catch (e) {}
    for (var name in opts.vars) root.style.setProperty(name, opts.vars[name]);
    root.style.setProperty("--vh", (window.innerHeight * 0.01) + "px");
    body.classList.add("msk-is-touch");
    if (opts.dark) body.classList.add("theme--dark");
    root.classList.add("lms-settings-" + opts.page);
    if (opts.lms91) root.classList.add("lms-91p");

    // Links meant for the Classic skin's "browser" frame stay in this view.
    var links = doc.getElementsByTagName("a");
    for (var l = 0; l < links.length; l++) {
        if (links[l].target == "browser") links[l].removeAttribute("target");
    }

    // Unsaved changes, asked about when leaving the page (see the app's Back and Done).
    window.lyrionModified = false;
    ["input", "textarea", "select"].forEach(function (type) {
        var elems = doc.getElementsByTagName(type);
        for (var e = 0; e < elems.length; e++) {
            (function (el) {
                if (el.id == "choose_setting" || el.onchange) return;
                el.onchange = el.onblur = function () {
                    window.lyrionModified = window.lyrionModified || el.value != el.defaultValue ||
                        ((el.type == "checkbox" || el.type == "radio") && el.checked != el.defaultChecked);
                };
            })(elems[e]);
        }
    });

    // Section picker: offer to save first, then switch (after the save's page load).
    var selector = doc.getElementById("choose_setting");
    if (selector) {
        root.classList.add("lms-settings-section-" + selector.value +
            (opts.lms9 && selector.value == "SETUP_PLUGINS" ? "_9" : ""));
        var current = selector.value;
        var change = selector.onchange;
        if (change && !selector.lyrionWrapped) {
            selector.lyrionWrapped = true;
            selector.onchange = function (ev) {
                var form = doc.forms.settingsForm;
                if (window.lyrionModified && form && confirm(opts.saveQuestion)) {
                    try { sessionStorage.setItem("lyrion.nextSection", selector.value); } catch (e) {}
                    selector.value = current;
                    form.submit();
                    return;
                }
                return change.call(selector, ev);
            };
            var next = null;
            try {
                next = sessionStorage.getItem("lyrion.nextSection");
                sessionStorage.removeItem("lyrion.nextSection");
            } catch (e) {}
            if (next && next != current) {
                selector.value = next;
                change.call(selector);
            }
        }
    }

    // Sliders next to number fields that LMS marks with a range.
    var inputs = byClass(doc, "input", "sliderInput_.+");
    for (var i = 0; i < inputs.length; i++) {
        var input = inputs[i];
        if (input.classList.contains("msk-modified")) continue;
        var classes = input.className.split(" ");
        for (var c = 0; c < classes.length; c++) {
            if (classes[c].indexOf("sliderInput_") != 0) continue;
            var parts = classes[c].substring("sliderInput_".length).split("_");
            if (parts.length < 2) break;
            (function (input, min, max, inc) {
                var slider = doc.createElement("input");
                slider.type = "range";
                slider.min = min;
                slider.max = max;
                slider.step = inc;
                slider.value = input.value;
                slider.classList.add("msk-slider");
                input.parentNode.insertBefore(slider, input);
                if (max <= 9999) input.classList.add("msk-slider-input");
                input.classList.add("msk-modified");
                input.min = min;
                input.max = max;
                slider.oninput = function () {
                    input.value = slider.value;
                    window.lyrionModified = true;
                };
                input.onchange = function () {
                    var val = parseInt(input.value);
                    if (val > max) input.value = max; else if (val < min) input.value = min;
                    slider.value = input.value;
                    window.lyrionModified = window.lyrionModified || input.value != input.defaultValue;
                };
            })(input, parseInt(parts[0]), parseInt(parts[1]), parts.length > 2 ? parseInt(parts[2]) : 1);
            break;
        }
    }

    // Collapsible sections, remembered between visits.
    function toggleSection(header) {
        var panel = doc.getElementById(header.id.replace(/_Header/, ""));
        if (!panel) return;
        var hidden = panel.classList.toggle("msk-hidden-section");
        header.parentElement.classList.toggle("msk-collapsed");
        try {
            if (hidden) localStorage.setItem("lyrion.section." + header.id, "1");
            else localStorage.removeItem("lyrion.section." + header.id);
        } catch (e) {}
    }
    var collapsables = byClass(doc, "div", "collapsableSection");
    for (var s = 0; s < collapsables.length; s++) {
        var header = collapsables[s];
        if (header.classList.contains("msk-modified")) continue;
        header.classList.add("msk-modified");
        var btn = doc.createElement("div");
        btn.classList.add("msk-expander-btn");
        header.parentNode.insertBefore(btn, header);
        var collapsed = false;
        try { collapsed = localStorage.getItem("lyrion.section." + header.id) == "1"; } catch (e) {}
        if (collapsed) toggleSection(header);
        header.onclick = function (ev) {
            var target = ev.target;
            if (!target.id) target = target.parentElement;
            toggleSection(target);
        };
    }
};
