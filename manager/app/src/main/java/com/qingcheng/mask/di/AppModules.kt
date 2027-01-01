package com.qingcheng.mask.di

import coil.ImageLoader
import com.qingcheng.mask.BuildConfig
import com.qingcheng.mask.data.AppSettingsRepository
import com.qingcheng.mask.data.application.ApplicationControlRepository
import com.qingcheng.mask.data.application.DynamicManagerRepository
import com.qingcheng.mask.data.count.CountRepository
import com.qingcheng.mask.data.download.DownloadRepository
import com.qingcheng.mask.data.file.ModuleFileRepository
import com.qingcheng.mask.data.flash.FlashRepository
import com.qingcheng.mask.data.kernel.KernelRepository
import com.qingcheng.mask.data.kernel.UmountRepository
import com.qingcheng.mask.data.kpm.KpmControlRepository
import com.qingcheng.mask.data.legacy.LegacyPatchRepository
import com.qingcheng.mask.data.legacy.LegacySuRepository
import com.qingcheng.mask.data.logging.BugreportRepository
import com.qingcheng.mask.data.logging.SulogRepository
import com.qingcheng.mask.data.module.ModuleActionRepository
import com.qingcheng.mask.data.module.ModuleCatalogRepository
import com.qingcheng.mask.data.module.ModulePreferencesRepository
import com.qingcheng.mask.data.module.ModuleRepository
import com.qingcheng.mask.data.network.NetworkRequestRepository
import com.qingcheng.mask.data.network.NetworkStatusRepository
import com.qingcheng.mask.data.network.WebResourceRepository
import com.qingcheng.mask.data.packageinfo.AppIconDataSource
import com.qingcheng.mask.data.packageinfo.InstalledPackageCache
import com.qingcheng.mask.data.packageinfo.InstalledPackageRepository
import com.qingcheng.mask.data.packageinfo.RootServiceRepository
import com.qingcheng.mask.data.packageinfo.SuperUserRepository
import com.qingcheng.mask.data.profile.ProfileRepository
import com.qingcheng.mask.data.profile.ProfileTemplateRepository
import com.qingcheng.mask.data.settings.LocaleHelper
import com.qingcheng.mask.data.settings.LocaleRepository
import com.qingcheng.mask.data.settings.SettingsPlatformRepository
import com.qingcheng.mask.data.shell.KsuCliRepository
import com.qingcheng.mask.data.shell.ShortcutRepository
import com.qingcheng.mask.data.startup.ApplicationInitializationRepository
import com.qingcheng.mask.data.startup.StartupRepository
import com.qingcheng.mask.data.susfs.SuSFSConfigHelper
import com.qingcheng.mask.data.susfs.SuSFSRepository
import com.qingcheng.mask.data.system.HomeRuntimeRepository
import com.qingcheng.mask.data.system.HomeStateRepository
import com.qingcheng.mask.data.text.HanziToPinyin
import com.qingcheng.mask.data.theme.MonetCompatColorSource
import com.qingcheng.mask.data.theme.ThemeRepository
import com.qingcheng.mask.data.update.ManagerUpdateRepository
import com.qingcheng.mask.data.webui.WebUiRepository
import com.qingcheng.mask.domain.text.TextTransliterator
import com.qingcheng.mask.domain.usecase.AddUmountPathUseCase
import com.qingcheng.mask.domain.usecase.ApplyLanguageUseCase
import com.qingcheng.mask.domain.usecase.BackupAllowlistUseCase
import com.qingcheng.mask.domain.usecase.CalculateInstalledModuleSizeUseCase
import com.qingcheng.mask.domain.usecase.CheckFlashModuleMountUseCase
import com.qingcheng.mask.domain.usecase.CheckManagerUpdateUseCase
import com.qingcheng.mask.domain.usecase.CleanSulogUseCase
import com.qingcheng.mask.domain.usecase.ClearDynamicManagerUseCase
import com.qingcheng.mask.domain.usecase.ConfigureSuLogUseCase
import com.qingcheng.mask.domain.usecase.ControlAppUseCase
import com.qingcheng.mask.domain.usecase.DeleteProfileTemplateUseCase
import com.qingcheng.mask.domain.usecase.EnableSulogUseCase
import com.qingcheng.mask.domain.usecase.EnqueueDownloadUseCase
import com.qingcheng.mask.domain.usecase.EnqueueManagerUpdateUseCase
import com.qingcheng.mask.domain.usecase.EnsureManagerInstalledUseCase
import com.qingcheng.mask.domain.usecase.ExecuteFlashOperationUseCase
import com.qingcheng.mask.domain.usecase.ExecuteModuleActionUseCase
import com.qingcheng.mask.domain.usecase.ExportProfileTemplatesUseCase
import com.qingcheng.mask.domain.usecase.ExtractModuleIdUseCase
import com.qingcheng.mask.domain.usecase.ExtractModuleNameUseCase
import com.qingcheng.mask.domain.usecase.FetchRemoteTextUseCase
import com.qingcheng.mask.domain.usecase.GenerateBugreportUseCase
import com.qingcheng.mask.domain.usecase.GetAppProfileUseCase
import com.qingcheng.mask.domain.usecase.GetAppSepolicyUseCase
import com.qingcheng.mask.domain.usecase.GetBooleanPreferenceUseCase
import com.qingcheng.mask.domain.usecase.GetCatalogModuleUseCase
import com.qingcheng.mask.domain.usecase.GetDefaultUmountModulesUseCase
import com.qingcheng.mask.domain.usecase.GetHomeBasicInfoUseCase
import com.qingcheng.mask.domain.usecase.GetInstallEnvironmentUseCase
import com.qingcheng.mask.domain.usecase.GetKernelFeatureSettingsUseCase
import com.qingcheng.mask.domain.usecase.GetKernelStatusUseCase
import com.qingcheng.mask.domain.usecase.GetManagerRuntimeInfoUseCase
import com.qingcheng.mask.domain.usecase.GetPlatformFeatureStatusUseCase
import com.qingcheng.mask.domain.usecase.GetProfileTemplateUseCase
import com.qingcheng.mask.domain.usecase.GetStringPreferenceUseCase
import com.qingcheng.mask.domain.usecase.GetStringSetPreferenceUseCase
import com.qingcheng.mask.domain.usecase.GetSuSFSStatusUseCase
import com.qingcheng.mask.domain.usecase.GetSuperUserAppGroupUseCase
import com.qingcheng.mask.domain.usecase.ImportAllowlistUseCase
import com.qingcheng.mask.domain.usecase.ImportProfileTemplatesUseCase
import com.qingcheng.mask.domain.usecase.InitializeApplicationUseCase
import com.qingcheng.mask.domain.usecase.IsLateLoadModeUseCase
import com.qingcheng.mask.domain.usecase.IsModuleUriAccessibleUseCase
import com.qingcheng.mask.domain.usecase.IsNetworkAvailableUseCase
import com.qingcheng.mask.domain.usecase.IsSoftRebootPreferredUseCase
import com.qingcheng.mask.domain.usecase.IsSystemLanguageSettingsUseCase
import com.qingcheng.mask.domain.usecase.LaunchSystemLanguageSettingsUseCase
import com.qingcheng.mask.domain.usecase.LoadSettingsPlatformUseCase
import com.qingcheng.mask.domain.usecase.ObserveCatalogModulesUseCase
import com.qingcheng.mask.domain.usecase.ObserveDownloadUseCase
import com.qingcheng.mask.domain.usecase.ObserveDynamicManagerStateUseCase
import com.qingcheng.mask.domain.usecase.ObserveInstalledModulesUseCase
import com.qingcheng.mask.domain.usecase.ObserveKernelFlashUseCase
import com.qingcheng.mask.domain.usecase.ObserveModuleCatalogOfflineUseCase
import com.qingcheng.mask.domain.usecase.ObserveModuleCatalogRefreshingUseCase
import com.qingcheng.mask.domain.usecase.ObserveProfileTemplateOfflineUseCase
import com.qingcheng.mask.domain.usecase.ObserveProfileTemplateRefreshingUseCase
import com.qingcheng.mask.domain.usecase.ObserveProfileTemplatesUseCase
import com.qingcheng.mask.domain.usecase.ObserveStartupStateUseCase
import com.qingcheng.mask.domain.usecase.ObserveSulogStateUseCase
import com.qingcheng.mask.domain.usecase.ObserveSuperUserStateUseCase
import com.qingcheng.mask.domain.usecase.ObserveUmountStateUseCase
import com.qingcheng.mask.domain.usecase.RebootUseCase
import com.qingcheng.mask.domain.usecase.RefreshDynamicManagerUseCase
import com.qingcheng.mask.domain.usecase.RefreshInstalledModulesUseCase
import com.qingcheng.mask.domain.usecase.RefreshModuleCatalogUseCase
import com.qingcheng.mask.domain.usecase.RefreshProfileTemplatesUseCase
import com.qingcheng.mask.domain.usecase.RefreshSulogUseCase
import com.qingcheng.mask.domain.usecase.RefreshSuperUsersUseCase
import com.qingcheng.mask.domain.usecase.RefreshUmountPathsUseCase
import com.qingcheng.mask.domain.usecase.RemovePreferenceUseCase
import com.qingcheng.mask.domain.usecase.RemoveUmountPathUseCase
import com.qingcheng.mask.domain.usecase.SaveModuleActionLogUseCase
import com.qingcheng.mask.domain.usecase.SaveProfileTemplateUseCase
import com.qingcheng.mask.domain.usecase.SelectDynamicManagerUseCase
import com.qingcheng.mask.domain.usecase.SetAppProfileUseCase
import com.qingcheng.mask.domain.usecase.SetAppSepolicyUseCase
import com.qingcheng.mask.domain.usecase.SetBooleanPreferenceUseCase
import com.qingcheng.mask.domain.usecase.SetDefaultUmountModulesUseCase
import com.qingcheng.mask.domain.usecase.SetKernelUmountEnabledUseCase
import com.qingcheng.mask.domain.usecase.SetManualDynamicManagerUseCase
import com.qingcheng.mask.domain.usecase.SetModuleEnabledUseCase
import com.qingcheng.mask.domain.usecase.SetModuleRemovedUseCase
import com.qingcheng.mask.domain.usecase.SetSelinuxHideEnabledUseCase
import com.qingcheng.mask.domain.usecase.SetStringPreferenceUseCase
import com.qingcheng.mask.domain.usecase.SetStringSetPreferenceUseCase
import com.qingcheng.mask.domain.usecase.SetSuEnabledUseCase
import com.qingcheng.mask.domain.usecase.StartKernelFlashUseCase
import com.qingcheng.mask.domain.usecase.SuSFSConfigUseCase
import com.qingcheng.mask.domain.usecase.TakeModuleUriPermissionUseCase
import com.qingcheng.mask.domain.usecase.TransliterateTextUseCase
import com.qingcheng.mask.domain.usecase.UpdateAppearanceUseCase
import com.qingcheng.mask.domain.usecase.UpdateCachedModuleEnabledUseCase
import com.qingcheng.mask.domain.usecase.UpdatePlatformSettingUseCase
import com.qingcheng.mask.domain.usecase.ValidateSepolicyUseCase
import com.qingcheng.mask.ui.activity.util.ThemeUtils
import com.qingcheng.mask.ui.component.ZipFileDetector
import com.qingcheng.mask.ui.theme.BackgroundManager
import com.qingcheng.mask.ui.theme.CardConfig
import com.qingcheng.mask.ui.theme.ThemeConfig
import com.qingcheng.mask.ui.util.module.Shortcut
import com.qingcheng.mask.ui.viewmodel.AppProfileViewModel
import com.qingcheng.mask.ui.viewmodel.DynamicManagerViewModel
import com.qingcheng.mask.ui.viewmodel.ExecuteModuleActionViewModel
import com.qingcheng.mask.ui.viewmodel.FlashViewModel
import com.qingcheng.mask.ui.viewmodel.HomeViewModel
import com.qingcheng.mask.ui.viewmodel.InstallViewModel
import com.qingcheng.mask.ui.viewmodel.KernelFlashViewModel
import com.qingcheng.mask.ui.viewmodel.MainIntentViewModel
import com.qingcheng.mask.ui.viewmodel.ModuleDetailViewModel
import com.qingcheng.mask.ui.viewmodel.ModuleRepoViewModel
import com.qingcheng.mask.ui.viewmodel.ModuleViewModel
import com.qingcheng.mask.ui.viewmodel.SettingsViewModel
import com.qingcheng.mask.ui.viewmodel.SuSFSViewModel
import com.qingcheng.mask.ui.viewmodel.SulogViewModel
import com.qingcheng.mask.ui.viewmodel.SuperUserViewModel
import com.qingcheng.mask.ui.viewmodel.TemplateEditorViewModel
import com.qingcheng.mask.ui.viewmodel.TemplateViewModel
import com.qingcheng.mask.ui.viewmodel.UmountManagerScreenViewModel
import com.qingcheng.mask.ui.webui.MonetColorsProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import me.zhanghai.android.appiconloader.coil.AppIconFetcher
import me.zhanghai.android.appiconloader.coil.AppIconKeyer
import okhttp3.Cache
import okhttp3.OkHttpClient
import org.koin.android.ext.koin.androidApplication
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

val applicationScopeQualifier = named("applicationScope")

val coreModule = module {
    single<CoroutineScope>(applicationScopeQualifier) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
    single {
        OkHttpClient.Builder()
            .cache(Cache(File(androidApplication().cacheDir, "okhttp"), 10L * 1024L * 1024L))
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", "QCMask/${BuildConfig.VERSION_CODE}")
                        .header("Accept-Language", Locale.getDefault().toLanguageTag())
                        .build()
                )
            }
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .build()
    }
    single {
        val application = androidApplication()
        val iconSize = application.resources.getDimensionPixelSize(android.R.dimen.app_icon_size)
        ImageLoader.Builder(application)
            .components {
                add(AppIconKeyer())
                add(AppIconFetcher.Factory(iconSize, false, application))
            }
            .build()
    }
}

val repositoryModule = module {
    single { KsuCliRepository(androidApplication()) }
    singleOf(::CountRepository)
    singleOf(::InstalledPackageCache)
    singleOf(::AppIconDataSource)
    singleOf(::RootServiceRepository)
    singleOf(::InstalledPackageRepository)
    single {
        SuperUserRepository(
            application = get(),
            cache = get(),
            installedPackageRepository = get(),
            profileRepository = get(),
            applicationScope = get(applicationScopeQualifier),
        )
    }
    single {
        AppSettingsRepository(
            context = androidApplication(),
            applicationScope = get(applicationScopeQualifier),
        )
    }
    singleOf(::StartupRepository)
    single {
        ApplicationInitializationRepository(
            application = get(),
            imageLoader = get(),
            applicationScope = get(applicationScopeQualifier),
            flashRepository = get(),
            ksuCliRepository = get(),
            monetCompatColorSource = get(),
        )
    }
    singleOf(::ManagerUpdateRepository)
    singleOf(::ApplicationControlRepository)
    singleOf(::DownloadRepository)
    single { FlashRepository(get(), get(applicationScopeQualifier), get(), get()) }
    singleOf(::KernelRepository)
    singleOf(::LegacyPatchRepository)
    singleOf(::LegacySuRepository)
    singleOf(::KpmControlRepository)
    singleOf(::HomeRuntimeRepository)
    singleOf(::HomeStateRepository)
    singleOf(::NetworkStatusRepository)
    singleOf(::NetworkRequestRepository)
    singleOf(::DynamicManagerRepository)
    singleOf(::SulogRepository)
    singleOf(::BugreportRepository)
    singleOf(::UmountRepository)
    singleOf(::ModuleCatalogRepository)
    singleOf(::ModuleRepository)
    singleOf(::ModulePreferencesRepository)
    singleOf(::ModuleActionRepository)
    singleOf(::WebResourceRepository)
    singleOf(::WebUiRepository)
    singleOf(::ModuleFileRepository)
    singleOf(::ProfileRepository)
    singleOf(::ProfileTemplateRepository)
    singleOf(::SuSFSConfigHelper)
    singleOf(::SuSFSRepository)
    singleOf(::MonetCompatColorSource)
    singleOf(::ThemeRepository)
    single {
        val themeRepository = get<ThemeRepository>()
        ThemeConfig(themeRepository::defaultSeedColor)
    }
    singleOf(::CardConfig)
    singleOf(::BackgroundManager)
    singleOf(::ThemeUtils)
    singleOf(::LocaleHelper)
    singleOf(::LocaleRepository)
    singleOf(::SettingsPlatformRepository)
    singleOf(::ShortcutRepository)
    singleOf(::Shortcut)
    singleOf(::MonetColorsProvider)
    singleOf(::ZipFileDetector)
    single { HanziToPinyin.create() } bind TextTransliterator::class
}

val useCaseModule = module {
    factoryOf(::InitializeApplicationUseCase)
    factoryOf(::GetHomeBasicInfoUseCase)
    factoryOf(::IsNetworkAvailableUseCase)
    factoryOf(::LoadSettingsPlatformUseCase)
    factoryOf(::UpdateAppearanceUseCase)
    factoryOf(::UpdatePlatformSettingUseCase)
    factoryOf(::GetPlatformFeatureStatusUseCase)
    factoryOf(::IsSoftRebootPreferredUseCase)
    factoryOf(::CheckManagerUpdateUseCase)
    factoryOf(::EnsureManagerInstalledUseCase)
    factoryOf(::RebootUseCase)
    factoryOf(::EnqueueDownloadUseCase)
    factoryOf(::EnqueueManagerUpdateUseCase)
    factoryOf(::ObserveDownloadUseCase)
    factoryOf(::GetKernelStatusUseCase)
    factoryOf(::GetInstallEnvironmentUseCase)
    factoryOf(::ExecuteFlashOperationUseCase)
    factoryOf(::CheckFlashModuleMountUseCase)
    factoryOf(::GetManagerRuntimeInfoUseCase)
    factoryOf(::GetKernelFeatureSettingsUseCase)
    factoryOf(::SetSuEnabledUseCase)
    factoryOf(::SetKernelUmountEnabledUseCase)
    factoryOf(::ConfigureSuLogUseCase)
    factoryOf(::SetSelinuxHideEnabledUseCase)
    factoryOf(::SetDefaultUmountModulesUseCase)
    factoryOf(::IsLateLoadModeUseCase)
    factoryOf(::GetAppProfileUseCase)
    factoryOf(::SetAppProfileUseCase)
    factoryOf(::GetAppSepolicyUseCase)
    factoryOf(::SetAppSepolicyUseCase)
    factoryOf(::ControlAppUseCase)
    factoryOf(::ValidateSepolicyUseCase)
    factoryOf(::GetDefaultUmountModulesUseCase)
    factoryOf(::GetSuSFSStatusUseCase)
    factoryOf(::SuSFSConfigUseCase)
    factoryOf(::ApplyLanguageUseCase)
    factoryOf(::IsSystemLanguageSettingsUseCase)
    factoryOf(::LaunchSystemLanguageSettingsUseCase)
    factoryOf(::GenerateBugreportUseCase)
    factoryOf(::ObserveStartupStateUseCase)
    factoryOf(::GetSuperUserAppGroupUseCase)
    factoryOf(::ObserveCatalogModulesUseCase)
    factoryOf(::ObserveModuleCatalogRefreshingUseCase)
    factoryOf(::ObserveModuleCatalogOfflineUseCase)
    factoryOf(::RefreshModuleCatalogUseCase)
    factoryOf(::GetCatalogModuleUseCase)
    factoryOf(::ObserveProfileTemplatesUseCase)
    factoryOf(::ObserveProfileTemplateRefreshingUseCase)
    factoryOf(::ObserveProfileTemplateOfflineUseCase)
    factoryOf(::RefreshProfileTemplatesUseCase)
    factoryOf(::GetProfileTemplateUseCase)
    factoryOf(::SaveProfileTemplateUseCase)
    factoryOf(::DeleteProfileTemplateUseCase)
    factoryOf(::ImportProfileTemplatesUseCase)
    factoryOf(::ExportProfileTemplatesUseCase)
    factoryOf(::GetBooleanPreferenceUseCase)
    factoryOf(::SetBooleanPreferenceUseCase)
    factoryOf(::GetStringPreferenceUseCase)
    factoryOf(::SetStringPreferenceUseCase)
    factoryOf(::GetStringSetPreferenceUseCase)
    factoryOf(::SetStringSetPreferenceUseCase)
    factoryOf(::ObserveDynamicManagerStateUseCase)
    factoryOf(::RefreshDynamicManagerUseCase)
    factoryOf(::SelectDynamicManagerUseCase)
    factoryOf(::SetManualDynamicManagerUseCase)
    factoryOf(::ClearDynamicManagerUseCase)
    factoryOf(::ObserveSulogStateUseCase)
    factoryOf(::RefreshSulogUseCase)
    factoryOf(::EnableSulogUseCase)
    factoryOf(::CleanSulogUseCase)
    factoryOf(::ObserveUmountStateUseCase)
    factoryOf(::RefreshUmountPathsUseCase)
    factoryOf(::AddUmountPathUseCase)
    factoryOf(::RemoveUmountPathUseCase)
    factoryOf(::ObserveKernelFlashUseCase)
    factoryOf(::StartKernelFlashUseCase)
    factoryOf(::RemovePreferenceUseCase)
    factoryOf(::ObserveSuperUserStateUseCase)
    factoryOf(::RefreshSuperUsersUseCase)
    factoryOf(::BackupAllowlistUseCase)
    factoryOf(::ImportAllowlistUseCase)
    factoryOf(::FetchRemoteTextUseCase)
    factoryOf(::IsModuleUriAccessibleUseCase)
    factoryOf(::TakeModuleUriPermissionUseCase)
    factoryOf(::ExtractModuleNameUseCase)
    factoryOf(::ExtractModuleIdUseCase)
    factoryOf(::ObserveInstalledModulesUseCase)
    factoryOf(::RefreshInstalledModulesUseCase)
    factoryOf(::CalculateInstalledModuleSizeUseCase)
    factoryOf(::UpdateCachedModuleEnabledUseCase)
    factoryOf(::ExecuteModuleActionUseCase)
    factoryOf(::SaveModuleActionLogUseCase)
    factoryOf(::SetModuleEnabledUseCase)
    factoryOf(::SetModuleRemovedUseCase)
    factoryOf(::TransliterateTextUseCase)
}

val viewModelModule = module {
    viewModel { parameters ->
        AppProfileViewModel(
            uid = parameters[0],
            packageName = parameters[1],
            getAppGroup = get(),
            getProfile = get(),
            getDefaultUmountModules = get(),
            setProfile = get(),
            getSepolicy = get(),
            setSepolicy = get(),
            controlApp = get(),
            validateSepolicy = get(),
        )
    }
    viewModelOf(::HomeViewModel)
    viewModelOf(::InstallViewModel)
    viewModelOf(::MainIntentViewModel)
    viewModelOf(::KernelFlashViewModel)
    viewModelOf(::SettingsViewModel)
    viewModelOf(::ModuleViewModel)
    viewModelOf(::SuperUserViewModel)
    viewModelOf(::SuSFSViewModel)
    viewModelOf(::ModuleRepoViewModel)
    viewModel { parameters -> ModuleDetailViewModel(parameters[0], get()) }
    viewModelOf(::TemplateViewModel)
    viewModel { parameters ->
        TemplateEditorViewModel(
            templateId = parameters[0],
            readOnly = parameters[1],
            isCreation = parameters[2],
            getTemplate = get(),
            saveTemplate = get(),
            deleteTemplate = get(),
        )
    }
    viewModelOf(::SulogViewModel)
    viewModelOf(::DynamicManagerViewModel)
    viewModelOf(::FlashViewModel)
    viewModelOf(::UmountManagerScreenViewModel)
    viewModel { parameters ->
        ExecuteModuleActionViewModel(
            moduleId = parameters[0],
            executeModuleAction = get(),
            saveModuleActionLog = get(),
        )
    }
}

val appModules = listOf(coreModule, repositoryModule, useCaseModule, viewModelModule)
