# Universal Web API deployment

On a Linux server with GNU Screen and a systemd user manager, keep the controlled browser on a dedicated display and profile. A desktop viewer can open that same display during an RDP session. Closing RDP leaves the controlled browser and its authenticated site session available to the API.

Bind the API to loopback and enable separate service and dashboard credentials. Configure MCQQBridge's OpenAI-compatible group provider with the base URL, the service credential and the model ID returned by `/v1/models`. The dashboard uses the dashboard credential. Verify an authenticated completion and a second completion that includes the previous turns in `messages`.

For an installed user unit, a foreground Screen session lets systemd supervise the API and still provides an attachable console.

```ini
[Service]
ExecStart=/usr/bin/screen -DmS mc-uwapi /absolute/path/to/python -u main.py
Restart=always

[Install]
WantedBy=default.target
```

Enable the configured unit with `systemctl --user enable --now universal-web-api.service`. Use `screen -r mc-uwapi` to attach and `Ctrl+A` then `D` to detach. Run `systemctl --user start universal-web-api.service` from the deployment's start hook. Run `systemctl --user stop universal-web-api.service` from its stop hook. If display and browser are separate units and the stop hook should stop them as well, stop those units explicitly.

For Docker clients, forward from an address on their bridge to the loopback listener and restrict the accepted source addresses to the intended containers. Keep service authentication enabled on the forwarded API.

Use a dedicated AstrBot configuration with the selected chat provider and an empty plugin set for MCQQBridge-managed group context. Other AstrBot configurations can keep their plugins. For an Afterglow backend, change only its chat-model base URL, service key and model. Its embedding settings and data directories continue to define its private history and retrieval.
