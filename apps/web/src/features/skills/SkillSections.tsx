import { useId } from 'react';
import { Icon } from '../../components/Icon';
import { VariableTextarea } from '../../components/VariableTextarea';
import type { Variable } from '../../domain/variables';
import {
  MAX_DESCRIPTION_LENGTH, MAX_SKILL_INSTRUCTIONS_LENGTH, MAX_SKILL_NAME_LENGTH, type SkillDefinition,
} from '../../domain/skills';
import { characterCount } from '../../domain/workspaces';
import { useT } from '../../i18n/i18n';
import { UnknownVariables } from '../agents/AgentSections';
import { Counter, FieldError, Section } from '../agents/FormParts';

interface SkillSectionsProps {
  draft: SkillDefinition;
  onChange: (change: Partial<SkillDefinition>) => void;
  disabled: boolean;
  /** The workspace's variables, suggested while {{ is typed; null while they load. */
  variables: readonly Variable[] | null;
}

/** The parts of a skill: when an agent should use it, and the steps. A skill holds no tools (ADR 0053). */
export function SkillSections({ draft, onChange, disabled, variables }: SkillSectionsProps) {
  const t = useT();
  const ids = {
    name: useId(), nameError: useId(), nameCount: useId(), description: useId(), descriptionHint: useId(),
    descriptionCount: useId(), instructions: useId(), instructionsHint: useId(), instructionsCount: useId(),
  };
  const nameLength = characterCount(draft.name.trim());
  const nameError = nameLength === 0 ? t('skill.problem.name-required')
    : nameLength > MAX_SKILL_NAME_LENGTH ? t('api.skill.name-too-long') : null;
  const descriptionLength = characterCount(draft.description.trim());
  const instructionsLength = characterCount(draft.instructions.trimEnd());

  return (
    <fieldset className="agent-sections" disabled={disabled}>
      <legend className="sr-only">{t('skill.sections')}</legend>
      <Section number={1} title={t('skill.section.about')} lead={t('skill.section.about.lead')}>
        <div className="field">
          <label htmlFor={ids.name}>{t('skill.name')}</label>
          <input id={ids.name} type="text" value={draft.name} onChange={(event) => onChange({ name: event.target.value })}
            aria-invalid={nameError !== null || undefined}
            aria-describedby={`${nameError ? ids.nameError : ''} ${ids.nameCount}`.trim()} />
          {nameError && <FieldError id={ids.nameError}>{nameError}</FieldError>}
          <Counter id={ids.nameCount} count={nameLength} max={MAX_SKILL_NAME_LENGTH} />
        </div>
        <div className="field">
          <label htmlFor={ids.description}>{t('skill.description')}</label>
          <textarea id={ids.description} rows={2} value={draft.description} placeholder={t('skill.description.placeholder')}
            onChange={(event) => onChange({ description: event.target.value })}
            aria-invalid={descriptionLength > MAX_DESCRIPTION_LENGTH || undefined}
            aria-describedby={`${ids.descriptionHint} ${ids.descriptionCount}`} />
          <span id={ids.descriptionHint} className={descriptionLength > MAX_DESCRIPTION_LENGTH ? 'hint error-text' : 'hint'}>
            {descriptionLength > MAX_DESCRIPTION_LENGTH ? t('api.skill.description-too-long') : t('skill.description.hint')}
          </span>
          <Counter id={ids.descriptionCount} count={descriptionLength} max={MAX_DESCRIPTION_LENGTH} />
        </div>
      </Section>

      <Section number={2} title={t('skill.section.instructions')} lead={t('skill.section.instructions.lead')}>
        <div className="field">
          <label htmlFor={ids.instructions} className="sr-only">{t('skill.section.instructions')}</label>
          <VariableTextarea id={ids.instructions} className="instructions" rows={14} value={draft.instructions}
            placeholder={t('skill.instructions.placeholder')} variables={variables}
            onChange={(instructions) => onChange({ instructions })}
            aria-invalid={instructionsLength > MAX_SKILL_INSTRUCTIONS_LENGTH || undefined}
            aria-describedby={`${ids.instructionsHint} ${ids.instructionsCount}`} />
          <span id={ids.instructionsHint} className={instructionsLength > MAX_SKILL_INSTRUCTIONS_LENGTH ? 'hint error-text' : 'hint'}>
            {instructionsLength > MAX_SKILL_INSTRUCTIONS_LENGTH ? t('api.skill.instructions-too-long')
              : <><Icon name="lock" size={14} /> {t('agent.instructions.safety')}</>}
          </span>
          <Counter id={ids.instructionsCount} count={instructionsLength} max={MAX_SKILL_INSTRUCTIONS_LENGTH} />
        </div>
        {variables && <UnknownVariables text={draft.instructions} variables={variables} />}
      </Section>
    </fieldset>
  );
}
