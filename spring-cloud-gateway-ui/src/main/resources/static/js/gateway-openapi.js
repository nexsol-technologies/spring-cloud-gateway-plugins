/*
 * Renders the aggregated OpenAPI contracts with Scalar.
 *
 * The list of contracts is the one SpringDoc exposes on its swagger-config endpoint, which
 * the OpenAPI hub keeps in sync with the discovered services. That list changes while the
 * page is open — a service registers, another one goes away — so it is polled. A poll never
 * re-configures Scalar: that takes the reader back to the first contract, the request client
 * included, whatever they were doing. A changed list is only announced, on the Refresh
 * button, and applied when the reader clicks it. When the hub aggregated nothing,
 * the contract of the gateway itself is shown, so the view is never empty for no reason.
 *
 * Scalar is handed the addresses of the contracts, so it fetches and parses only the one
 * on screen, whichever format it is served in.
 *
 * The vendor extensions Scalar does not know about are rendered by a plugin, from the
 * mapping of extension name to label the page carries. The plugin registry matches an
 * extension by its exact name, so an undeclared extension is not rendered.
 */
(function () {
	'use strict';

	var POLL_MS = 15000;

	var mount = document.getElementById('gw-openapi');
	var error = document.getElementById('gw-openapi-error');
	var count = document.getElementById('gw-openapi-count');
	var refresh = document.getElementById('gw-openapi-refresh');
	var auto = document.getElementById('gw-openapi-auto');
	if (!mount) {
		return;
	}

	var instance = null;
	var signature = null;
	var shown = '';

	var tryIt = mount.dataset.tryIt !== 'false';

	/** The extensions to render, keyed by name, each with the label it reads under. */
	var extensions = (function () {
		try {
			return JSON.parse(mount.dataset.extensionLabels || '{}');
		}
		catch (ignored) {
			return {};
		}
	})();

	function readable(value) {
		if (Array.isArray(value)) {
			return value
				.map(function (item) {
					return item !== null && typeof item === 'object' ? JSON.stringify(item) : item;
				})
				.join(', ');
		}
		if (value !== null && typeof value === 'object') {
			return JSON.stringify(value);
		}
		return String(value);
	}

	/**
	 * The component Scalar renders for one extension.
	 *
	 * The value is read off the attributes: Vue camel-cases declared prop names, so
	 * `x-roles` would be looked up as `xRoles`. The render function returns a string
	 * because the standalone bundle ships no template compiler.
	 */
	function extensionComponent(name, label) {
		return {
			inheritAttrs: false,
			render: function () {
				return label + ' — ' + readable(this.$attrs[name]);
			}
		};
	}

	/** Scalar builds the plugin by calling it, so the registry is handed this factory. */
	function extensionsPlugin() {
		return {
			name: 'gateway-ui-extensions',
			extensions: Object.keys(extensions).map(function (name) {
				return { name: name, component: extensionComponent(name, extensions[name] || name) };
			})
		};
	}

	/*
	 * What Scalar is drawn in, on top of the styles it ships with.
	 *
	 * Its dark palette is a neutral near-black with a blue accent, which lands as a hole in
	 * the middle of a console whose dark theme is a blue-green slate. The variables below
	 * are the ones the bundle declares on `.dark-mode`; they are restated here in the
	 * colours of the console. The selector is doubled to raise its specificity above the
	 * bundle's own `.dark-mode`, so this does not depend on which stylesheet is injected
	 * last.
	 *
	 * Light mode is left alone: Scalar's white already sits on the near-white page.
	 */
	var CUSTOM_CSS = [
		// Bootstrap and the bundle both name utility classes `opacity-0` and `m-auto`, and those
		// of Bootstrap are !important. A dialog of Scalar carries the two: the first keeps it
		// invisible once open, the animation revealing it losing to !important, and the second
		// takes away its top margin, which drops it to the bottom of the window.
		'.scalar-modal.opacity-0 { opacity: 1 !important; }',
		'.scalar-modal[class*="mt-[20svh]"] { margin-top: 20svh !important; }',
		'.scalar-modal[class*="mt-[15svh]"] { margin-top: 15svh !important; }',
		// The sections of the request client are headings sized by what surrounds them, until
		// Bootstrap gives every h2 the size of a page title.
		'.scalar-client h2 { font-size: inherit; }',
		'.dark-mode.dark-mode {',
		'  --scalar-background-1: #0f1929;',
		'  --scalar-background-2: #1e293b;',
		'  --scalar-background-3: #2b3b55;',
		'  --scalar-background-card: #1e293b;',
		'  --scalar-color-1: #e2e8f0;',
		'  --scalar-color-2: #a3b1c6;',
		'  --scalar-color-3: #94a3b8;',
		'  --scalar-color-accent: #4ade80;',
		'  --scalar-background-accent: rgba(52, 208, 104, .14);',
		'  --scalar-border-color: rgba(226, 232, 240, .12);',
		'}'
	].join('\n');

	function configuration(sources) {
		return {
			// The agent flag is read off the active source, so it is set on each of them
			// as well as on the page.
			sources: sources.map(function (source) {
				return Object.assign({ agent: { disabled: true } }, source);
			}),
			darkMode: window.gatewayUi.theme() === 'dark',
			hideDarkModeToggle: true,
			// Scalar enables its AI agent by itself when the page is served from localhost.
			// Its control is a form next to the search box, and it captures the clicks of
			// its own area.
			agent: { disabled: true },
			// Same trigger for the 'Generate MCP' entry at the foot of the sidebar: the
			// bundle shows it on a localhost, '.test', '.example', '.invalid' or
			// '.localhost' address, and on any address it fails to parse.
			mcp: { disabled: true },
			// Same trigger again for a toolbar, its 'Generate SDK' and 'Deploy API' entries,
			// and a dialog that opens by itself over the console: all of them sell Scalar's
			// hosted services.
			showDeveloperTools: 'never',
			// The menu of an operation offers to open it in ChatGPT, Claude and others, which
			// hands them the address of the contract.
			hideOpenInAiLinks: true,
			// On by default. The gateway this console documents may be the only host it is
			// allowed to reach.
			telemetry: false,
			// Off by default. The token and the ticked scopes are kept in the local
			// storage of the console origin, under 'scalar-reference-auth-<document>'.
			// That storage outlives the console session, so signing out removes them:
			// see the sign-out handler of gateway-ui.js.
			persistAuth: true,
			// The only entry into the request client from this layout, and the flag the
			// bundle also gates the authentication panel on.
			hideTestRequestButton: !tryIt,
			// The 'Open API Client' link at the foot of the sidebar, which leaves the
			// console for https://client.scalar.com carrying the document URL.
			hideClientButton: true,
			customCss: CUSTOM_CSS,
			plugins: [extensionsPlugin]
		};
	}

	function fail() {
		mount.style.display = 'none';
		if (error) {
			error.style.display = '';
		}
	}

	/**
	 * Draws the list, or only announces it.
	 *
	 * @param {Array} descriptors the contracts read
	 * @param {boolean} asked whether the reader asked for it, rather than a poll
	 */
	function apply(descriptors, asked) {
		if (!descriptors.length) {
			if (!instance) {
				fail();
			}
			return;
		}
		// The signature covers the list of contracts, not their content: an unchanged poll
		// must neither re-render the page nor re-download every document.
		var next = JSON.stringify(descriptors);
		if (next === signature) {
			announce(false);
			return;
		}
		if (!window.Scalar || !window.Scalar.createApiReference) {
			fail();
			return;
		}
		if (instance && !asked) {
			announce(true);
			return;
		}
		signature = next;
		shown = descriptors.length + (descriptors.length > 1 ? ' contracts' : ' contract');
		announce(false);
		render(descriptors);
	}

	function announce(changed) {
		if (count) {
			count.textContent = shown + (changed ? ' · list changed' : '');
		}
		if (refresh) {
			refresh.classList.toggle('btn-primary', changed);
			refresh.classList.toggle('btn-outline-primary', !changed);
			refresh.title = changed ? 'The list of contracts changed: refresh to apply it' : '';
		}
	}

	function render(sources) {
		if (instance && instance.updateConfiguration) {
			instance.updateConfiguration(configuration(sources));
			return;
		}
		mount.style.display = '';
		if (error) {
			error.style.display = 'none';
		}
		instance = window.Scalar.createApiReference(mount, configuration(sources));
	}

	function fallbackSources() {
		var documentUrl = mount.dataset.documentUrl;
		return documentUrl ? [{ title: 'Gateway', url: documentUrl }] : [];
	}

	/**
	 * Reads the list of contracts.
	 *
	 * @param {boolean} asked whether the reader asked for it, rather than a poll
	 */
	function load(asked) {
		var configUrl = mount.dataset.configUrl;
		if (!configUrl) {
			apply(fallbackSources(), asked);
			return;
		}
		fetch(configUrl, { headers: { Accept: 'application/json' }, cache: 'no-store' })
			.then(function (response) {
				return response.ok ? response.json() : null;
			})
			.then(function (config) {
				if (!config) {
					unread();
					return;
				}
				var urls = Array.isArray(config.urls) ? config.urls : [];
				var sources = urls
					.filter(function (entry) {
						return entry && entry.url;
					})
					.map(function (entry) {
						return { title: entry.name || entry.url, url: entry.url };
					});
				apply(sources.length ? sources : fallbackSources(), asked);
			})
			.catch(unread);
	}

	/*
	 * A list that could not be read. On the first load the contract of the gateway itself
	 * is shown in its place. Later it changes nothing: swapping the page to that single
	 * contract for one failed poll, and back on the next, loses the reader their place
	 * twice.
	 */
	function unread() {
		if (signature === null) {
			apply(fallbackSources());
		}
	}

	var live = window.gatewayUi.poller(load, POLL_MS);

	if (refresh) {
		refresh.addEventListener('click', function () {
			load(true);
		});
	}
	if (auto) {
		auto.addEventListener('change', function () {
			live(auto.checked);
		});
	}

	// Restored before the first load, which polls or not according to it.
	window.gatewayUi.remember(auto);

	load();
	live(!auto || auto.checked);
})();
