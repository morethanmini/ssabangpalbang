const { AndroidConfig, withAndroidManifest, withStringsXml } = require('@expo/config-plugins');

const { resolveAppLinkOrigin } = require('../appLinkOrigin');

const ASSET_STATEMENTS_RESOURCE = 'asset_statements';

function buildAssetStatements(websiteOrigin) {
  return JSON.stringify([
    {
      relation: ['delegate_permission/common.handle_all_urls'],
      target: {
        namespace: 'web',
        site: websiteOrigin,
      },
    },
  ]).replace(/"/g, '\\"');
}

/**
 * 웹 도메인은 app.config.ts 가 appLinkOrigin.js 로 정해 넘깁니다(FE-018).
 * 넘기지 않으면 같은 규칙으로 직접 정합니다.
 */
function withInstalledRelatedApps(config, props = {}) {
  const assetStatements = buildAssetStatements(
    props.origin ?? resolveAppLinkOrigin(process.env.EXPO_PUBLIC_APP_LINK_ORIGIN),
  );

  config = withAndroidManifest(config, (manifestConfig) => {
    const application = AndroidConfig.Manifest.getMainApplicationOrThrow(manifestConfig.modResults);
    AndroidConfig.Manifest.addMetaDataItemToMainApplication(
      application,
      ASSET_STATEMENTS_RESOURCE,
      `@string/${ASSET_STATEMENTS_RESOURCE}`,
      'resource',
    );
    return manifestConfig;
  });

  return withStringsXml(config, (stringsConfig) => {
    AndroidConfig.Strings.setStringItem(
      [
        {
          $: { name: ASSET_STATEMENTS_RESOURCE, translatable: 'false' },
          _: assetStatements,
        },
      ],
      stringsConfig.modResults,
    );
    return stringsConfig;
  });
}

module.exports = withInstalledRelatedApps;
