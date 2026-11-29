import { useT } from '../../i18n/i18n';

/** Home (ADR 0035): empty until Flows, where work in a workspace will start. Only its title shows. */
export function HomePage() {
  const t = useT();
  return (
    <section className="page" aria-labelledby="home-title">
      <div className="page-h"><h1 id="home-title">{t('home.title')}</h1></div>
    </section>
  );
}
