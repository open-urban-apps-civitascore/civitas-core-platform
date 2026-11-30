'use client'

import { zodResolver } from '@hookform/resolvers/zod'
import { useTranslations } from 'next-intl'
import { useEffect, useMemo } from 'react'
import { useForm, UseFormReturn } from 'react-hook-form'

import { ContentCard } from '@/components/content-card/ContentCard'
import { CopyButton } from '@/components/copy-button/CopyButton'
import { DetailsFieldContainer } from '@/components/form/DetailsFieldContainer'
import { Switch } from '@/components/form/fields/Switch'
import { SubHeader } from '@/components/page-header/sub-header/SubHeader'
import type { Tab } from '@/components/segmented-control-bar/SegmentedControlBar'
import { Form } from '@/components/ui/form'
import { usePlatformFeatures } from '@/hooks/use-platform-features'
import { Dataset } from '@/types/datasets'
import {
  API_TYPE_QUERY,
  DEFAULTS_BY_TYPE,
  NamedApi,
  NgsiLdApiFormData,
  NgsiLdApiFormSchema,
  StaApiFormData,
} from '@/types/namedApis'
import { getContextLinks } from '@/utils/namedApis'

import { useApiConfig } from '../../hooks/useApiConfig'
import { ApiConfigTab, ApiConfigWrapper } from '../ApiConfigWrapper'
import { BaseInfoForm } from '../base-info/BaseInfoForm'
import { NotificationAllowlistField } from './NotificationAllowlistField'

interface NgsiLdApiConfigPageProps {
  dataset: Dataset
  existingApi?: NamedApi
  testId?: string
}

export const NgsiLdApiConfigPage = ({ dataset, existingApi, testId }: NgsiLdApiConfigPageProps) => {
  const t = useTranslations('datasets.overview.completion.apis.config')
  const { isNgsiLdEnabled } = usePlatformFeatures()
  const apiType = API_TYPE_QUERY.NGSI_LD
  const defaults = DEFAULTS_BY_TYPE[apiType]

  const otherNamedApis = useMemo(
    () => (dataset.namedApis ?? []).filter(a => a.slug !== existingApi?.slug),
    [dataset.namedApis, existingApi?.slug],
  )
  const existingSlugs = useMemo(() => otherNamedApis.map(a => a.slug), [otherNamedApis])
  const formSchema = useMemo(() => NgsiLdApiFormSchema({ existingSlugs }), [existingSlugs])
  const initialSlug = existingApi?.slug ?? defaults.defaultSlug
  const contextLinks = existingApi ? getContextLinks(existingApi) : []

  const ngsiLdDefaults: NgsiLdApiFormData = {
    type: API_TYPE_QUERY.NGSI_LD,
    baseInfo: {
      name: existingApi?.name ?? '',
      slug: initialSlug,
      description: existingApi?.description ?? '',
      persistence: defaults.persistenceValue,
    },
    // Off by default. Hidden with the NGSI-LD feature off, but the saved value stays.
    subscriptionsEnabled: existingApi?.subscriptionsEnabled ?? false,
    // Off by default. Hidden with the NGSI-LD feature off, but the saved value stays.
    writesEnabled: existingApi?.writesEnabled ?? false,
    // Empty by default: no subscription is possible until the Data Owner adds a target.
    notificationAllowlist: existingApi?.notificationAllowlist ?? [],
  }

  const form = useForm<NgsiLdApiFormData>({
    resolver: zodResolver(formSchema),
    mode: 'onChange',
    defaultValues: ngsiLdDefaults,
  })

  useEffect(() => {
    form.reset(ngsiLdDefaults)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [existingApi?.id])

  const {
    isReadOnly,
    isLoading,
    isExitModalOpen,
    setIsExitModalOpen,
    urlPreviewSlug,
    updateMode,
    handleSlugBlur,
    handleExit,
    handleDiscardAndExit,
    handleSaveAndExit,
    handleSubmit,
  } = useApiConfig({
    form,
    dataset,
    existingApi,
    otherNamedApis,
    initialSlug,
  })

  const notificationAllowlist = form.watch('notificationAllowlist')
  const typeLabel = t(`title.${apiType}`)
  const tabs: Tab<ApiConfigTab>[] = [
    { value: 'basicInfo', label: 'datasets.overview.completion.apis.config.tabs.basicInfo' },
  ]
  const completedTabs: ApiConfigTab[] = form.formState.isValid ? ['basicInfo'] : []

  return (
    <ApiConfigWrapper
      dataset={dataset}
      isReadOnly={isReadOnly}
      hasUnsavedChanges={form.formState.isDirty}
      isFormValid={form.formState.isValid}
      isLoading={isLoading}
      tabs={tabs}
      selectedTab="basicInfo"
      onTabChange={() => {}}
      completedTabs={completedTabs}
      typeLabel={typeLabel}
      testId={testId}
      isExitModalOpen={isExitModalOpen}
      onExitModalOpenChange={setIsExitModalOpen}
      onEdit={() => updateMode(true)}
      onExit={handleExit}
      onDiscard={handleDiscardAndExit}
      onSaveAndExit={handleSaveAndExit}
      onSubmit={handleSubmit}
    >
      <Form {...form}>
        <ContentCard>
          <BaseInfoForm
            form={form as unknown as UseFormReturn<StaApiFormData>}
            apiType={apiType}
            isReadOnly={isReadOnly}
            datasetId={dataset.id}
            typeLabel={typeLabel}
            urlPreviewSlug={urlPreviewSlug}
            onSlugBlur={handleSlugBlur}
          />
        </ContentCard>
        {isNgsiLdEnabled && (
          <ContentCard className="mt-6" data-testid="ngsiLdSubscriptions">
            <DetailsFieldContainer className="pt-0 last:border-b-0">
              <Switch
                form={form}
                name="subscriptionsEnabled"
                label={t('ngsiLd.subscriptionsEnabled')}
                isReadOnly={isReadOnly}
              />
              <p className="text-sm text-muted-foreground mt-2">{t('ngsiLd.subscriptionsEnabledHint')}</p>
            </DetailsFieldContainer>
            <DetailsFieldContainer className="last:border-b-0" data-testid="ngsiLdWrites">
              <Switch form={form} name="writesEnabled" label={t('ngsiLd.writesEnabled')} isReadOnly={isReadOnly} />
              <p className="text-sm text-muted-foreground mt-2">{t('ngsiLd.writesEnabledHint')}</p>
            </DetailsFieldContainer>
            <DetailsFieldContainer className="last:border-b-0" data-testid="ngsiLdNotificationAllowlist">
              <NotificationAllowlistField
                allowlist={notificationAllowlist}
                onChange={allowlist =>
                  form.setValue('notificationAllowlist', allowlist, { shouldDirty: true, shouldValidate: true })
                }
                isReadOnly={isReadOnly}
              />
            </DetailsFieldContainer>
          </ContentCard>
        )}
        {contextLinks.length > 0 && (
          <ContentCard className="mt-6" data-testid="ngsiLdContextLinks">
            <DetailsFieldContainer className="pt-0 pb-3">
              <SubHeader title={t('ngsiLd.contextsTitle')} titleClassName="text-2xl leading-none font-bold" />
              <p className="text-sm text-muted-foreground mt-2">{t('ngsiLd.contextsHint')}</p>
            </DetailsFieldContainer>
            {contextLinks.map(link => (
              <DetailsFieldContainer key={link.href} className="grid gap-1 last:border-b-0">
                <span className="text-sm font-medium">{link.title}</span>
                <span className="flex items-center gap-2">
                  <span className="flex-1 text-sm break-all text-muted-foreground">{link.href}</span>
                  <CopyButton
                    text={link.href}
                    successMessage={t('ngsiLd.copyContextSuccess')}
                    ariaLabel={t('ngsiLd.copyContext', { title: link.title ?? link.href })}
                    data-testid={`ngsiLdCopyContext-${link.title ?? link.href}`}
                  />
                </span>
              </DetailsFieldContainer>
            ))}
          </ContentCard>
        )}
      </Form>
    </ApiConfigWrapper>
  )
}
