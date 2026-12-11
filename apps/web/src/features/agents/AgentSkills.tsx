import { useState } from 'react';
import { Icon } from '../../components/Icon';
import { Pill } from '../../components/Pill';
import { usePopover } from '../../components/usePopover';
import type { AgentDefinition } from '../../domain/agents';
import { MAX_SKILLS, type FollowedSkill, type SkillRow, skillRows, type SkillSummary } from '../../domain/skills';
import { useT } from '../../i18n/i18n';
import { NEW_SKILL_HREF, SKILLS_HREF, skillHref } from '../../navigation';

interface AgentSkillsProps {
  draft: AgentDefinition;
  /** What the server said about the skills it saved. */
  followed: FollowedSkill[];
  skills: SkillSummary[];
  onChange: (change: Partial<AgentDefinition>) => void;
}

/**
 * The skills an agent follows, as each is saved (ADR 0066). A skill only adds instructions and turns no tool on
 * (ADR 0051).
 */
export function AgentSkills({ draft, followed, skills, onChange }: AgentSkillsProps) {
  const t = useT();
  const popover = usePopover();
  const [notice, setNotice] = useState<string | null>(null);
  const rows = skillRows(draft.skills, followed, skills);
  const active = skills.filter((skill) => skill.status === 'ACTIVE');
  const addable = active.filter((skill) => !draft.skills.includes(skill.id));
  const full = draft.skills.length >= MAX_SKILLS;

  function add(skill: SkillSummary) {
    popover.setOpen(false);
    popover.button.current?.focus();
    onChange({ skills: [...draft.skills, skill.id] });
    setNotice(t('agent.skills.added', { name: skill.name }));
  }

  /** The button pressed goes away, so focus moves to Add, which stays. */
  const keepFocus = () => requestAnimationFrame(() => popover.button.current?.focus());

  function remove(row: SkillRow) {
    keepFocus();
    onChange({ skills: draft.skills.filter((id) => id !== row.skillId) });
    setNotice(row.skill ? t('agent.skills.removed', { name: row.skill.name }) : null);
  }

  return (
    <>
      {rows.length === 0 && <p className="muted">{t('agent.skills.none')}</p>}
      {rows.length > 0 && (
        <ul className="skill-rows">
          {rows.map((row) => (
            <li key={row.skillId} className="skill-row">
              <span className="nico sm"><Icon name="skill" size={18} /></span>
              {row.skill ? (
                <span className="grow">
                  <span className="skill-row-top">
                    <b>{row.skill.name}</b>
                    <Pill tone="info">{t(`skill.source.${row.skill.source}`)}</Pill>
                    {!row.skill.ready && <Pill tone="info">{t('skill.state.attention')}</Pill>}
                  </span>
                  <small>{row.skill.description}</small>
                  <span className="skill-row-links">
                    <a href={skillHref(row.skillId)} aria-label={t('agent.skills.openLabel', { name: row.skill.name })}>
                      {t('agent.skills.open')}
                    </a>
                  </span>
                </span>
              ) : (
                <span className="grow skill-warn"><Icon name="alert" size={14} /> {t('agent.skills.missing')}</span>
              )}
              <button type="button" className="icon-btn" onClick={() => remove(row)}
                aria-label={t('agent.skills.removeLabel', { name: row.skill?.name ?? t('agent.skills.missingName') })}>
                <Icon name="close" size={18} />
              </button>
            </li>
          ))}
        </ul>
      )}
      <div className="add skill-add" ref={popover.root} onKeyDown={popover.onKeyDown} onBlur={popover.onBlur}>
        <button ref={popover.button} type="button" className="btn sm" aria-expanded={popover.open} aria-haspopup="dialog"
          onClick={popover.toggle} disabled={full}>
          <Icon name="plus" size={16} /> {t('agent.skills.add')}
        </button>
        {full && <span className="hint">{t('agent.skills.full', { max: MAX_SKILLS })}</span>}
        {popover.open && (
          <div className="menu skill-menu" role="group" aria-label={t('agent.skills.menu')} data-popover>
            <div className="menu-h">{t('agent.skills.menu')}</div>
            {addable.length === 0 && (
              <p className="muted menu-empty">{t(active.length > 0 ? 'agent.skills.allAdded' : 'agent.skills.noneYet')}</p>
            )}
            {addable.map((skill) => (
              <button key={skill.id} type="button" className="mitem" onClick={() => add(skill)}>
                <span className="mtext">
                  <span className="mname">{skill.name}</span>
                  <span className="mdesc">{t(`skill.source.${skill.source}`)} · {skill.description}</span>
                </span>
              </button>
            ))}
            <div className="menu-sep" />
            <a className="mitem" href={NEW_SKILL_HREF}>
              <span className="mtext"><span className="mname accent">{t('agent.skills.new')}</span>
                <span className="mdesc">{t('agent.skills.new.desc')}</span></span>
            </a>
            <a className="mitem" href={SKILLS_HREF}>
              <span className="mtext"><span className="mname">{t('agent.skills.browse')}</span>
                <span className="mdesc">{t('agent.skills.browse.desc')}</span></span>
            </a>
          </div>
        )}
      </div>
      <p className="inline-status" role="status">{notice}</p>
    </>
  );
}
