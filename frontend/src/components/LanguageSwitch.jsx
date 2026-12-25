import { ToggleButton, ToggleButtonGroup } from '@mui/material';
import { LANGUAGES } from '../i18n/translate';
import { useTranslation } from '../i18n/useTranslation';

const LanguageSwitch = ({ sx }) => {
  const { language, setLanguage, t } = useTranslation();
  return (
    <ToggleButtonGroup
      exclusive
      size="small"
      value={language}
      onChange={(event, next) => next && setLanguage(next)}
      aria-label={t('Language')}
      sx={sx}
    >
      {LANGUAGES.map(({ code, label }) => (
        <ToggleButton key={code} value={code} aria-label={label} sx={{ px: 1.25, py: 0.5 }}>
          {code.toUpperCase()}
        </ToggleButton>
      ))}
    </ToggleButtonGroup>
  );
};

export default LanguageSwitch;
