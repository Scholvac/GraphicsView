/*
 * GraphicsViewWeb bridge. Injected into every document before any page script runs.
 * Provides the global `gvw` object:
 *
 *   gvw.on(topic, fn)          receive Java events (bridge.publish / bridge.setState); returns unsubscribe fn
 *   gvw.emit(topic, data)      send an event to Java (bridge.subscribe)
 *   gvw.call(name, ...args)    call a Java function (bridge.registerFunction) -> Promise
 *   gvw.expose(name, fn)       make a JS function callable from Java (bridge.call)
 *   gvw.ready()                tell Java the page is initialised
 *   gvw.setCursor(css)         cursor shown by the Java component over the page
 *   gvw.onViewport(fn)         receive the synchronised GraphicsView viewport; fn may return a Promise.
 *                              The frame is acknowledged once fn resolved and the page rendered.
 *   gvw.viewport               the last received viewport (or null)
 *   gvw.sceneToPixel(x, y)     scene coordinate -> CSS pixel of the current viewport
 *   gvw.pixelToScene(px, py)   inverse
 */
(function () {
	'use strict';
	if (window.gvw && window.gvw.__installed) return;

	function post(msg) {
		try {
			window.__gvwPost(JSON.stringify(msg));
		} catch (e) { /* binding not available (e.g. page opened outside GraphicsViewWeb) */ }
	}

	const handlers = new Map();
	const sticky = new Map();
	const exposed = new Map();
	const pending = new Map();
	let nextCallId = 1;

	function dispatch(topic, data) {
		const list = handlers.get(topic);
		if (!list) return;
		for (const fn of [...list]) {
			try { fn(data); } catch (e) { console.error('gvw handler for ' + topic + ' failed', e); }
		}
	}

	function nextFrame() {
		return new Promise(res => requestAnimationFrame((ts) => res(ts)));
	}

	// ---- frame marker: two 8x8 CSS px blocks in the top left corner (inside the overscan margin).
	// Block 1 encodes (seq mod 512) with 3 bits per colour channel, block 2 its complement (511 - value)
	// as checksum. The coarse levels survive JPEG compression.
	let markerA = null, markerB = null;
	function level(v) { return Math.round(v * 255 / 7); }
	function markerColor(v) { return 'rgb(' + level((v >> 6) & 7) + ',' + level((v >> 3) & 7) + ',' + level(v & 7) + ')'; }
	function setFrameMarker(seq) {
		if (!document.body) return;
		if (!markerA || !markerA.isConnected) {
			const mk = (left) => {
				const d = document.createElement('div');
				d.style.cssText = 'position:fixed;top:0;left:' + left + 'px;width:8px;height:8px;z-index:2147483647;pointer-events:none;margin:0;padding:0;border:0;opacity:1;transform:none;';
				d.setAttribute('aria-hidden', 'true');
				document.documentElement.appendChild(d);
				return d;
			};
			markerA = mk(0);
			markerB = mk(8);
		}
		const v = ((seq % 512) + 512) % 512;
		markerA.style.background = markerColor(v);
		markerB.style.background = markerColor(511 - v);
	}

	function resolvePath(name) {
		let ctx = window, fn = window;
		for (const part of name.split('.')) {
			ctx = fn;
			fn = fn == null ? undefined : fn[part];
		}
		return typeof fn === 'function' ? fn.bind(ctx) : undefined;
	}

	const gvw = {
		__installed: true,
		version: '1.0',
		viewport: null,

		on(topic, fn) {
			if (!handlers.has(topic)) handlers.set(topic, new Set());
			handlers.get(topic).add(fn);
			if (sticky.has(topic)) {
				try { fn(sticky.get(topic)); } catch (e) { console.error(e); }
			}
			return () => handlers.get(topic).delete(fn);
		},

		emit(topic, data) {
			post({ t: 'event', topic: topic, data: data === undefined ? null : data });
		},

		call(name, ...args) {
			const id = nextCallId++;
			return new Promise((resolve, reject) => {
				pending.set(id, { resolve, reject });
				post({ t: 'call', id: id, name: name, args: args });
			});
		},

		expose(name, fn) { exposed.set(name, fn); },

		ready() { post({ t: 'ready' }); },

		/** CSS cursor name shown by the Java component while the pointer is over the page. */
		setCursor(css) { gvw.emit('gvw:cursor', css || 'default'); },

		onViewport(fn) {
			return gvw.on('gvw:viewport', async (vp) => {
				gvw.viewport = vp;
				try {
					await fn(vp);
				} catch (e) {
					console.error('viewport handler failed', e);
				}
				if (gvw.viewport !== vp) return; // superseded meanwhile
				// The frame marker is composited in the same frame as the content changes made by fn.
				// Java decodes it from every received frame to place the frame at exactly this viewport.
				setFrameMarker(vp.seq);
				await nextFrame();
				gvw.emit('gvw:viewport-ack', { seq: vp.seq });
			});
		},

		sceneToPixel(x, y) {
			const m = gvw.viewport && gvw.viewport.matrix; // scene -> css px  [a,b,c,d,e,f]
			if (!m) return [x, y];
			return [m[0] * x + m[2] * y + m[4], m[1] * x + m[3] * y + m[5]];
		},

		pixelToScene(px, py) {
			const m = gvw.viewport && gvw.viewport.matrix;
			if (!m) return [px, py];
			const det = m[0] * m[3] - m[1] * m[2];
			const x = px - m[4], y = py - m[5];
			return [(m[3] * x - m[2] * y) / det, (-m[1] * x + m[0] * y) / det];
		},

		_recv(msg) {
			switch (msg.t) {
				case 'event':
					if (msg.sticky) sticky.set(msg.topic, msg.data);
					dispatch(msg.topic, msg.data);
					break;
				case 'result': {
					const p = pending.get(msg.id);
					if (p) {
						pending.delete(msg.id);
						if (msg.ok) p.resolve(msg.value); else p.reject(new Error(msg.error));
					}
					break;
				}
			}
			return true;
		},

		async _invoke(name, args) {
			const fn = exposed.get(name) || resolvePath(name);
			if (!fn) throw new Error('No JS function "' + name + '"');
			const res = await fn(...(args || []));
			return res === undefined ? null : res;
		}
	};

	Object.defineProperty(window, 'gvw', { value: gvw, writable: false, configurable: false });

	// Forward uncaught errors to Java (logged there) - extremely helpful in a headless browser.
	window.addEventListener('error', (e) => post({ t: 'error', message: String(e.message), source: String(e.filename) + ':' + e.lineno }));
	window.addEventListener('unhandledrejection', (e) => post({ t: 'error', message: 'Unhandled rejection: ' + String(e.reason && e.reason.stack || e.reason) }));

	post({ t: 'hello' });
})();
