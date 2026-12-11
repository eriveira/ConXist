import { type PointerEvent as ReactPointerEvent, type ReactNode, useEffect, useRef, useState } from 'react';
import { api } from '../../api/client';
import { CutText } from '../../components/CutText';
import { Icon } from '../../components/Icon';
import { usePopover } from '../../components/usePopover';
import { CONNECTION_ROLES, type ConnectionRole, type McpServer, withRole } from '../../domain/mcps';
import { type Translate, useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { problemMessage } from '../../i18n/problems';
import { McpLogo, McpStatusPill } from '../../components/McpParts';

/**
 * A card on the board: a connection, or an API (an integration, ADR 0027), which is only ever a tool.
 *
 * @param summary where it is, how ConXist signs in, its tools and who uses them
 * @param href    its own page in Settings
 */
export interface Connection {
  server: McpServer;
  api: boolean;
  summary: string;
  href: string;
}

const roleName = (role: ConnectionRole, t: Translate) => t(`conn.role.${role}` as MessageKey);

/**
 * Settings › Connections (ADR 0035, ADR 0065): one table, a group of rows per role, Sources, Repositories, Storage and
 * Tools, top to bottom, then the APIs under Integrations; a connection with two roles has a row in both. Dragging a row up or down into another group moves it from that role to
 * the other, and a group it can't play is dimmed and takes no drop. The row's Roles button does the same with a
 * keyboard or a screen reader: it gives or takes off one role, or moves the row to another role as a drag does. A connection keeps at least one role.
 */
export function ConnectionsBoard({ connections, storage, onChanged }: {
  connections: readonly Connection[];
  /** The workspace's storage card (ADR 0033), shown first under Storage. */
  storage?: ReactNode;
  onChanged: (server: McpServer) => void;
}) {
  const t = useT();
  /** The connection being dragged, and the role of the row it left. */
  const [drag, setDrag] = useState<{ server: McpServer; from: ConnectionRole } | null>(null);
  const dragging = drag?.server ?? null;
  const [over, setOver] = useState<ConnectionRole | null>(null);
  const [saving, setSaving] = useState<string | null>(null);
  const [said, setSaid] = useState<{ text: string; ok: boolean } | null>(null);
  const [problem, setProblem] = useState<string | null>(null);
  /** Tools that change things, ticked while it was not a tool: giving it Tool lets agents use them, so it asks first. */
  const [confirm, setConfirm] = useState<{ server: McpServer; roles: ConnectionRole[]; changers: string[] } | null>(null);
  const refocus = useRef<string | null>(null);
  const apis = connections.filter((connection) => connection.api);

  // Taking a role off removes the row from that group; focus goes to its Roles button in a group it still shows in.
  useEffect(() => {
    const id = refocus.current;
    if (!id || saving) return;
    refocus.current = null;
    if (document.activeElement && document.activeElement !== document.body) return;
    document.querySelector<HTMLButtonElement>(`[data-roles-for="${id}"]`)?.focus();
  }, [connections, saving]);

  function ask(server: McpServer, roles: ConnectionRole[]) {
    const changers = server.tools.filter((tool) => tool.allowed && !tool.readOnly).map((tool) => tool.title || tool.name);
    if (roles.includes('TOOL') && !server.roles.includes('TOOL') && changers.length > 0) {
      setConfirm({ server, roles, changers });
      return;
    }
    void give(server, roles);
  }

  async function give(server: McpServer, roles: ConnectionRole[]) {
    setConfirm(null);
    if (roles.length === 0) {
      setSaid({ text: t('conn.roles.last'), ok: false });
      return;
    }
    refocus.current = server.id;
    setSaving(server.id);
    setProblem(null);
    setSaid(null);
    try {
      const saved = await api.setMcpRoles(server.id, roles);
      onChanged(saved);
      setSaid({ ok: true, text: t('conn.roles.saved', { name: saved.name, roles: saved.roles.map((role) => roleName(role, t)).join(', ') }) });
    } catch (error) {
      setProblem(problemMessage(error, t));
    } finally {
      setSaving(null);
    }
  }

  const takes = (server: McpServer, from: ConnectionRole, role: ConnectionRole) => role !== from && server.playable.includes(role);

  /** Moves the row of `from` into `role`: it takes that role and leaves `from`; a role it already plays only loses `from`. */
  function drop(server: McpServer, from: ConnectionRole, role: ConnectionRole) {
    if (role === from) return;
    if (!server.playable.includes(role)) {
      setSaid({ text: t('conn.drop.no', { name: server.name }), ok: false });
      return;
    }
    ask(server, withRole(withRole(server.roles, from, false), role, true));
  }

  /**
   * Drags a row with the pointer (mouse, pen or touch), not the browser's own drag and drop, which some browsers drop
   * part way. The row follows the pointer; the group under it is where it lands when the button is let go.
   */
  function startDrag(server: McpServer, from: ConnectionRole, event: ReactPointerEvent<HTMLLIElement>) {
    if (event.button !== 0 || saving || confirm) return;
    if ((event.target as Element).closest('button, a, input, label, fieldset, [data-popover]')) return;
    const row = event.currentTarget;
    const startY = event.clientY;
    const startX = event.clientX;
    let moving = false;
    let target: ConnectionRole | null = null;
    const roleAt = (x: number, y: number) => {
      const role = document.elementFromPoint?.(x, y)?.closest<HTMLElement>('[data-role]')?.dataset.role as ConnectionRole | undefined;
      return role && takes(server, from, role) ? role : null;
    };
    const move = (each: PointerEvent) => {
      if (!moving && Math.abs(each.clientY - startY) + Math.abs(each.clientX - startX) < 5) return;
      if (!moving) {
        moving = true;
        row.classList.add('lifted');
        setDrag({ server, from });
      }
      each.preventDefault();
      row.style.transform = `translate(${each.clientX - startX}px, ${each.clientY - startY}px)`;
      target = roleAt(each.clientX, each.clientY);
      setOver(target);
    };
    const end = (each: PointerEvent) => {
      window.removeEventListener('pointermove', move);
      window.removeEventListener('pointerup', end);
      window.removeEventListener('pointercancel', end);
      row.classList.remove('lifted');
      row.style.transform = '';
      setDrag(null);
      setOver(null);
      if (moving && each.type === 'pointerup' && target) drop(server, from, target);
    };
    window.addEventListener('pointermove', move);
    window.addEventListener('pointerup', end);
    window.addEventListener('pointercancel', end);
  }

  return (
    <>
      {problem && (
        <p className="alert error" role="alert">
          <Icon name="alert" size={18} /><span className="grow">{problem}</span>
          <button type="button" className="btn sm ghost" onClick={() => setProblem(null)} aria-label={t('explore.close')}>
            <Icon name="close" size={16} />
          </button>
        </p>
      )}
      {confirm && (
        <div className="alert warn conn-confirm" role="alertdialog" aria-labelledby="conn-confirm-title" aria-describedby="conn-confirm-body">
          <Icon name="alert" size={18} />
          <div className="grow">
            <p id="conn-confirm-title"><b>{t('conn.confirm.title', { name: confirm.server.name })}</b></p>
            <p id="conn-confirm-body">{t('conn.confirm.body', { tools: confirm.changers.join(', ') })}</p>
            <div className="conn-confirm-actions">
              <button type="button" className="btn sm primary" autoFocus onClick={() => void give(confirm.server, confirm.roles)}>
                {t('conn.confirm.yes')}</button>
              <button type="button" className="btn sm ghost" onClick={() => setConfirm(null)}>{t('conn.confirm.no')}</button>
            </div>
          </div>
        </div>
      )}
      <div className={`conn-board${dragging ? ' dragging' : ''}`}>
        {CONNECTION_ROLES.map((role) => {
          const here = connections.filter((connection) => !connection.api && connection.server.roles.includes(role));
          const dim = !!dragging && !dragging.playable.includes(role);
          return (
            <section key={role} aria-labelledby={`conn-col-${role}`} data-role={role}
              className={`conn-col role-${role}${dim ? ' no' : ''}${over === role ? ' over' : ''}`}>
              <div className="conn-col-h">
                <h3 id={`conn-col-${role}`}><span className={`role-dot ${role}`} aria-hidden="true" />{t(`conn.col.${role}` as MessageKey)}</h3>
                {dim && <p className="conn-col-no" aria-hidden="true">{t(`conn.role.${role}.cant` as MessageKey)}</p>}
              </div>
              {here.length === 0 && !(role === 'STORAGE' && storage) ? (
                <p className="conn-col-empty">{t(`conn.col.${role}.empty` as MessageKey)}</p>
              ) : (
                <ul className="conn-cards">
                  {role === 'STORAGE' && storage}
                  {here.map((connection) => (
                    <ConnectionCard key={connection.server.id} connection={connection} role={role}
                      saving={saving === connection.server.id} busy={!!saving || !!confirm}
                      onPointerDown={(event) => startDrag(connection.server, role, event)}
                      onRoles={(roles) => ask(connection.server, roles)} />
                  ))}
                </ul>
              )}
            </section>
          );
        })}
        {apis.length > 0 && (
          <section aria-labelledby="conn-col-INTEGRATIONS" className={`conn-col role-INTEGRATIONS${dragging ? ' no' : ''}`}>
            <div className="conn-col-h">
              <h3 id="conn-col-INTEGRATIONS"><span className="role-dot INTEGRATIONS" aria-hidden="true" />{t('conn.col.INTEGRATIONS')}</h3>
            </div>
            <ul className="conn-cards">
              {apis.map((connection) => (
                <ConnectionCard key={connection.server.id} connection={connection} role="TOOL" saving={false}
                  busy={!!saving || !!confirm} onPointerDown={() => undefined} onRoles={() => undefined} />
              ))}
            </ul>
          </section>
        )}
      </div>
      <p className="save-status" role="status">
        {saving ? t('conn.roles.saving') : said && <><Icon name={said.ok ? 'check' : 'info'} size={16} /> {said.text}</>}
      </p>
    </>
  );
}

function ConnectionCard({ connection, role, saving, busy, onPointerDown, onRoles }: {
  connection: Connection; role: ConnectionRole; saving: boolean; busy: boolean;
  onPointerDown: (event: ReactPointerEvent<HTMLLIElement>) => void; onRoles: (roles: ConnectionRole[]) => void;
}) {
  const t = useT();
  const { server, api: isApi } = connection;
  const menu = usePopover<HTMLDivElement>();
  const menuId = `conn-roles-${server.id}-${role}`;
  /** The roles this row can move to, as a drag into that group would. */
  const moveTo = CONNECTION_ROLES.filter((each) => each !== role && server.playable.includes(each) && !server.roles.includes(each));
  // The menu holds boxes, not buttons: focus goes to the first one the person can change.
  useEffect(() => {
    if (menu.open) menu.root.current?.querySelector<HTMLInputElement>('[data-popover] input:not([disabled])')?.focus();
  }, [menu.open, menu.root]);

  return (
    <li className={`conn${saving ? ' busy' : ''}${isApi ? '' : ' movable'}`} onPointerDown={isApi ? undefined : onPointerDown}
      title={isApi ? undefined : t('conn.drag', { name: server.name })}>
      <div className="conn-top">
        {!isApi && <span className="conn-grip" aria-hidden="true"><Icon name="grip" size={18} /></span>}
        <McpLogo name={server.name} icon={server.icon} />
        <span className="grow conn-text">
          <span className="vendor-name">{server.name} <McpStatusPill status={server.status} /></span>
          <CutText className="csub" text={connection.summary} />
        </span>
      </div>
      <div className="conn-foot">
        <span className="conn-chips">
          {isApi && <span className="role-chip">{t('conn.api')}</span>}
          {!isApi && server.roles.map((each) => <span key={each} className={`role-chip ${each}`}>{roleName(each, t)}</span>)}
        </span>
        <span className="conn-actions">
          {!isApi && (
            <div className="conn-menu" ref={menu.root} onKeyDown={menu.onKeyDown} onBlur={menu.onBlur}>
              <button ref={menu.button} type="button" className="btn sm" aria-expanded={menu.open} aria-controls={menuId}
                data-roles-for={server.id} aria-label={t('conn.roles.label', { name: server.name })} onClick={menu.toggle}>
                {t('conn.roles')} <Icon name="down" size={14} />
              </button>
              {menu.open && (
                <fieldset id={menuId} className="roles-menu" data-popover>
                  <legend className="sr-only">{t('conn.roles.label', { name: server.name })}</legend>
                  {CONNECTION_ROLES.map((each) => {
                    const playable = server.playable.includes(each);
                    return (
                      <label key={each} className={playable ? undefined : 'off'}>
                        <input type="checkbox" checked={server.roles.includes(each)} disabled={!playable}
                          onChange={(event) => { if (!busy) onRoles(withRole(server.roles, each, event.target.checked)); }} />
                        <span>{roleName(each, t)}
                          <small>{t(`conn.role.${each}.${playable ? 'what' : 'cant'}` as MessageKey)}</small></span>
                      </label>
                    );
                  })}
                  {moveTo.length > 0 && (
                    <div className="roles-move">
                      {moveTo.map((each) => (
                          <button key={each} type="button" className="btn sm" disabled={busy}
                            onClick={() => onRoles(withRole(withRole(server.roles, role, false), each, true))}>
                            {t('conn.move', { role: roleName(each, t) })}
                          </button>
                        ))}
                    </div>
                  )}
                </fieldset>
              )}
            </div>
          )}
          <a className="btn sm ghost" href={connection.href}
            aria-label={t('mcp.manage.label', { name: server.name })}>{t('mcp.manage')}</a>
        </span>
      </div>
      {isApi && <span className="sr-only">{t('conn.api.only')}</span>}
    </li>
  );
}
