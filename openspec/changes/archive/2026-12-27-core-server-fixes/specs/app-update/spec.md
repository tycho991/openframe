## ADDED Requirements

### Requirement: Dialog time starts when the dialog opens
The 10 minutes of the installation dialog SHALL start when the dialog opens on the frame, not when the request is accepted. If a check running at the request makes a newer update ready first, the dialog SHALL install that update, and the state SHALL name its version.

#### Scenario: Newer release found during a request
- **WHEN** 0.4.0 is ready, a check that downloads 0.5.0 for 15 minutes runs, and a client asks for the installation during it
- **THEN** the dialog for 0.5.0 opens after the download, the state names 0.5.0, and the dialog stays for 10 minutes
