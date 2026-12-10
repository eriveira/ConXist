import { useEffect, useRef } from 'react';
import { useT } from '../../i18n/i18n';

/** The width the scene is drawn at; narrower panels scale it down so it always shows whole. */
const STAGE_WIDTH = 680;

/**
 * A flow running in ConXist, tilted over a floor grid with cards floating above it (mock signin-v2). Decoration only:
 * hidden from screen readers, and still under reduced motion.
 */
export function SignInScene() {
  const t = useT();
  const box = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const element = box.current;
    if (!element) return;
    const fit = () => element.style.setProperty('--k', String(Math.min(1, (element.clientWidth + 30) / STAGE_WIDTH)));
    fit();
    if (typeof ResizeObserver === 'undefined') return;
    const observer = new ResizeObserver(fit);
    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  return (
    <div className="scene-box" ref={box}>
      <div className="scene" aria-hidden="true">
        <div className="scene-floor" />
        <div className="scene-tilt"><div className="scene-drift">
          <div className="scene-win">
            <div className="scene-bar"><i /><i /><i /><span>conxist.ai/#/flows</span></div>
            <div className="scene-tabs">
              <b>{t('signin.scene.tab.release')}</b><span>{t('signin.scene.tab.specs')}</span>
              <span>{t('signin.scene.tab.support')}</span><span>{t('signin.scene.tab.review')}</span>
            </div>
            <div className="scene-canvas">
              <svg viewBox="0 0 580 250" preserveAspectRatio="none">
                <defs>
                  <linearGradient id="signin-lit" gradientUnits="userSpaceOnUse" x1="0" x2="580" y1="0" y2="0">
                    <stop offset="0" className="scene-stop-a" /><stop offset="1" className="scene-stop-b" />
                  </linearGradient>
                </defs>
                <path className="scene-wire" d="M128 58 C 170 58, 160 125, 196 125" />
                <path className="scene-wire" d="M128 192 C 170 192, 160 125, 196 125" />
                <path className="scene-wire" d="M316 125 H 360" />
                <path className="scene-wire dim" d="M480 125 C 510 125, 510 212, 470 212" />
              </svg>
              <i className="scene-pkt p1" /><i className="scene-pkt p2" /><i className="scene-pkt p3" />
              <div className="scene-nd at-gh done"><em>{t('signin.scene.source')}</em>GitHub<small>{t('signin.scene.prs')}</small></div>
              <div className="scene-nd at-pl done"><em>{t('signin.scene.source')}</em>Plaud<small>{t('signin.scene.sync')}</small></div>
              <div className="scene-nd at-ag done">
                <em>{t('signin.scene.agent', { model: 'Claude' })}</em>{t('signin.scene.writer')}<small>v3</small>
              </div>
              <div className="scene-nd at-gt now"><em>{t('signin.scene.person')}</em>{t('signin.scene.approve')}<small>Dana</small></div>
              <div className="scene-nd at-sv">
                <em>{t('signin.scene.agent', { model: 'OpenAI' })}</em>{t('signin.scene.email')}<small>{t('signin.scene.waits')}</small>
              </div>
            </div>
          </div>
          <div className="scene-card c-log">
            <div className="scene-head">{t('signin.scene.log')}</div>
            <ol>
              <li><time>13:02</time>{t('signin.scene.log.prs')}</li>
              <li><time>13:02</time>{t('signin.scene.log.sync')}</li>
              <li><time>13:03</time>{t('signin.scene.log.answer')}</li>
              <li className="wait"><time>13:03</time>{t('signin.scene.log.waiting')}</li>
            </ol>
          </div>
          <div className="scene-card c-models">
            <div className="scene-head">{t('signin.scene.models')}</div>
            <div className="scene-m"><span className="scene-dot" />Claude<small>{t('signin.scene.writer')}</small></div>
            <div className="scene-m"><span className="scene-dot" />OpenAI<small>{t('signin.scene.email')}</small></div>
          </div>
          <div className="scene-card c-gate">
            <div className="scene-head">{t('signin.scene.gate')}</div>
            <div className="scene-gate"><span className="ok">{t('signin.scene.approve')}</span><span>{t('signin.scene.reject')}</span></div>
          </div>
          <div className="scene-card c-hub">
            <div className="scene-head">{t('signin.scene.hub')}</div>
            <div className="scene-chips">
              <span>GitHub</span><span>Bitbucket</span><span>Plaud</span><span>{t('signin.scene.storage')}</span>
              <span>{t('signin.scene.mcp')}</span><span>APIs</span>
            </div>
          </div>
        </div></div>
      </div>
    </div>
  );
}
