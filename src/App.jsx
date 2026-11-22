import { useState } from "react";

const navigation = [
  { id: "overview", label: "Overview", icon: "◫" },
  { id: "jobs", label: "SMS jobs", icon: "▤" },
  { id: "gateways", label: "Gateways", icon: "▦" },
  { id: "activity", label: "Activity", icon: "◷" },
  { id: "settings", label: "Settings", icon: "⚙" }
];

function StatusPill({ children, tone = "muted" }) {
  return <span className={`status-pill ${tone}`}><i />{children}</span>;
}

function EmptyState({ title, detail }) {
  return (
    <div className="empty-state">
      <div className="empty-icon">⌁</div>
      <strong>{title}</strong>
      <p>{detail}</p>
    </div>
  );
}

function Overview() {
  return (
    <>
      <div className="page-heading">
        <div>
          <div className="eyebrow">CONTROL CENTRE</div>
          <h1>Gateway overview</h1>
          <p>Monitor your registered SMS gateway phones and controller activity.</p>
        </div>
        <StatusPill tone="warning">Controller not connected</StatusPill>
      </div>

      <div className="notice">
        <div className="notice-mark">!</div>
        <div>
          <strong>Waiting for backend connection</strong>
          <p>This console is running in preview mode. Live gateway status, job queues and controls will appear after the secure controller endpoint is configured.</p>
        </div>
      </div>

      <section className="metric-grid">
        <article className="metric-card">
          <div className="metric-label">Ready worker phones</div>
          <div className="metric-value">—</div>
          <div className="metric-foot">Local + paired Gateway workers</div>
        </article>
        <article className="metric-card">
          <div className="metric-label">Unstarted devices</div>
          <div className="metric-value">—</div>
          <div className="metric-foot">Shared operation work pool</div>
        </article>
        <article className="metric-card">
          <div className="metric-label">Active requester turn</div>
          <div className="metric-value">—</div>
          <div className="metric-foot">One account; multiple worker phones</div>
        </article>
        <article className="metric-card">
          <div className="metric-label">Inter-user quiet interval</div>
          <div className="metric-value safety-value">2 min</div>
          <div className="metric-foot">Starts after the prior turn resolves</div>
        </article>
      </section>

      <div className="content-grid">
        <section className="panel">
          <div className="panel-heading">
            <div><h2>Hybrid worker allocation</h2><p>One operation shared across available phones</p></div>
            <StatusPill>Adaptive</StatusPill>
          </div>
          <div className="feature-list">
            <div className="feature-row"><span className="feature-number">01</span><div><strong>Equal initial allocation</strong><p>Eligible local and paired Gateway phones receive an even starting share.</p></div></div>
            <div className="feature-row"><span className="feature-number">02</span><div><strong>Live work stealing</strong><p>An Idle worker can claim unstarted devices from a busy, offline or suspended worker.</p></div></div>
            <div className="feature-row"><span className="feature-number">03</span><div><strong>Safe device ownership</strong><p>An SMS already sent stays with its original attempt until reply or timeout.</p></div></div>
          </div>
        </section>
        <section className="panel">
          <div className="panel-heading">
            <div><h2>Requester turn</h2><p>Server-controlled Gateway queue</p></div>
            <StatusPill tone="success">120 sec</StatusPill>
          </div>
          <div className="feature-list">
            <div className="feature-row"><span className="feature-number">A</span><div><strong>One account at a time</strong><p>A user's phones are workers for one turn, not separate competing users.</p></div></div>
            <div className="feature-row"><span className="feature-number">B</span><div><strong>Reply window first</strong><p>Standard checks allow 120 seconds; Partner checks allow 180 seconds.</p></div></div>
            <div className="feature-row"><span className="feature-number">C</span><div><strong>Then two minutes quiet</strong><p>The next account starts only after the previous turn resolves and the separate 120-second interval passes.</p></div></div>
          </div>
        </section>
      </div>

      <section className="panel safety-panel">
        <div className="safety-icon">盾</div>
        <div className="safety-copy">
          <strong>Shared results and automatic worker recovery</strong>
          <p>Authorised users can read the latest device cache with its original timestamp. Repeated unusable results are compared with peer Gateways before a worker is suspended; its unstarted work is reassigned and recovery requires three consecutive valid results in probation.</p>
        </div>
        <StatusPill tone="success">Safety rules retained</StatusPill>
      </section>
    </>
  );
}

function SectionPage({ section }) {
  const copy = {
    jobs: ["SMS jobs", "One operation can run across local and paired Gateway workers.", "No live job data is loaded. When connected, each operation will show per-worker progress, shared device results, in-flight protection, and separate worker or whole-operation cancellation."],
    gateways: ["Gateway devices", "Manage readiness, result quality and recovery for each phone.", "No live Gateway registrations are loaded. Connected workers will show Ready, Busy, Suspect, Suspended or Probation status, with last heartbeat and recent result-quality evidence."],
    activity: ["Activity log", "Review queue turns, reassignment, quality decisions and safety events.", "No live activity is loaded. The controller will record each turn start/end, two-minute quiet interval, worker suspension, device reassignment, late result and recovery check."],
    settings: ["Controller settings", "Configure worker distribution and secure controller connection.", "The controller is not connected. The approved policy is equal initial allocation followed by adaptive balancing, with a server-controlled two-minute quiet interval between requester accounts."]
  }[section];
  return (
    <div className="page-heading">
      <div>
        <div className="eyebrow">DEVMonitor GATEWAY</div>
        <h1>{copy[0]}</h1>
        <p>{copy[1]}</p>
      </div>
      <StatusPill tone="warning">Preview only</StatusPill>
      <div className="section-placeholder panel">
        <EmptyState title={copy[2]} detail="No sample or fabricated live data is shown." />
      </div>
    </div>
  );
}

export default function App() {
  const [active, setActive] = useState("overview");
  const selected = navigation.find(item => item.id === active);
  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <div className="brand-mark">D</div>
          <div><strong>DevMonitor</strong><span>GATEWAY 5.0</span></div>
        </div>
        <div className="workspace-label">WORKSPACE</div>
        <nav aria-label="Main navigation">
          {navigation.map(item => (
            <button key={item.id} className={active === item.id ? "nav-item active" : "nav-item"} onClick={() => setActive(item.id)}>
              <span className="nav-icon">{item.icon}</span>{item.label}
              {item.id === "jobs" && <span className="nav-count">—</span>}
            </button>
          ))}
        </nav>
        <div className="sidebar-bottom">
          <div className="connection-dot" />
          <div><strong>Offline preview</strong><span>Controller disconnected</span></div>
        </div>
      </aside>

      <main className="main-area">
        <header className="topbar">
          <div className="breadcrumb">Gateway <span>/</span> {selected.label}</div>
          <div className="topbar-right"><span className="preview-tag">PREVIEW MODE</span><div className="avatar">G</div></div>
        </header>
        <div className="page-content">
          {active === "overview" ? <Overview /> : <SectionPage section={active} />}
          <footer>DevMonitor Gateway 5.0 <span>•</span> Secure controller connection required for live operations</footer>
        </div>
      </main>
    </div>
  );
}
