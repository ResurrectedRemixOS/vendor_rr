PRODUCT_VERSION_MAJOR = 24
PRODUCT_VERSION_MINOR = 0

ifeq ($(LINEAGE_VERSION_APPEND_TIME_OF_DAY),true)
    LINEAGE_BUILD_DATE := $(shell date -u +%Y%m%d_%H%M%S)
else
    LINEAGE_BUILD_DATE := $(shell date -u +%Y%m%d)
endif

# RR's signing keys: vendor/rr-priv/keys, or where an older checkout keeps them, as long as
# they hold RR's own platform private key (sha256 of its public key, taken from platform.pk8).
RR_PLATFORM_KEY_SHA256 := cb2212f7f515d8261ce81377552709ba2022c10afd3ab26994e9da777b4d3642
RR_KEYS := $(firstword $(foreach d,vendor/rr-priv/keys vendor/lineage-priv/keys,$(if \
    $(filter $(RR_PLATFORM_KEY_SHA256),$(firstword $(shell openssl pkey -inform DER -in $(d)/platform.pk8 \
        -pubout -outform DER 2>/dev/null | sha256sum 2>/dev/null))),$(d))))

# Set LINEAGE_BUILDTYPE from the env RELEASE_TYPE, for jenkins compat

ifndef LINEAGE_BUILDTYPE
    ifdef RELEASE_TYPE
        # Starting with "LINEAGE_" is optional
        RELEASE_TYPE := $(shell echo $(RELEASE_TYPE) | sed -e 's|^LINEAGE_||g')
        LINEAGE_BUILDTYPE := $(RELEASE_TYPE)
    else ifneq ($(RR_KEYS),)
        # Builds signed with RR's keys are official, every other build is unofficial.
        LINEAGE_BUILDTYPE := OFFICIAL
    else
        LINEAGE_BUILDTYPE := UNOFFICIAL
    endif
endif

# Filter out random types, so it'll reset to UNOFFICIAL
ifeq ($(filter OFFICIAL RELEASE NIGHTLY SNAPSHOT EXPERIMENTAL,$(LINEAGE_BUILDTYPE)),)
    LINEAGE_BUILDTYPE := UNOFFICIAL
    LINEAGE_EXTRAVERSION :=
endif

ifneq ($(LINEAGE_BUILDTYPE),UNOFFICIAL)
    ifeq ($(RR_KEYS),)
        $(error $(LINEAGE_BUILDTYPE) builds need RR's signing keys in vendor/rr-priv/keys, and openssl)
    endif
endif

ifeq ($(LINEAGE_BUILDTYPE), UNOFFICIAL)
    ifneq ($(TARGET_UNOFFICIAL_BUILD_ID),)
        LINEAGE_EXTRAVERSION := -$(TARGET_UNOFFICIAL_BUILD_ID)
    endif
endif

LINEAGE_VERSION_SUFFIX := $(LINEAGE_BUILD_DATE)-$(LINEAGE_BUILDTYPE)$(LINEAGE_EXTRAVERSION)-$(LINEAGE_BUILD)

# Platform version. Lineage's build still keys off 24.0.
LINEAGE_VERSION := $(PRODUCT_VERSION_MAJOR).$(PRODUCT_VERSION_MINOR)-$(LINEAGE_VERSION_SUFFIX)

# About phone reads ro.lineage.version, so that property carries this string.
RR_DISPLAY_VERSION := ResurrectedRemix-$(LINEAGE_VERSION_SUFFIX)
LINEAGE_DISPLAY_VERSION := $(RR_DISPLAY_VERSION)

PRODUCT_PRODUCT_PROPERTIES += \
    ro.lineage.version=$(RR_DISPLAY_VERSION) \
    ro.lineage.display.version=$(RR_DISPLAY_VERSION) \
    ro.lineage.build.version=$(PRODUCT_VERSION_MAJOR).$(PRODUCT_VERSION_MINOR) \
    ro.lineage.releasetype=$(LINEAGE_BUILDTYPE) \
    ro.rr.display.version=$(RR_DISPLAY_VERSION) \
    ro.rr.device=$(LINEAGE_BUILD) \
    ro.rr.build.variant=$(if $(filter true,$(WITH_GMS)),gapps,vanilla)

# Shown in About phone > Android version and in the OTA json. Set it in the
# device's rr_<device>.mk before the vendor/rr inherit. No spaces.
RR_MAINTAINER ?=

# OTA json download link. {device}, {build} (the zip name without .zip) and {filename} expand.
RR_OTA_DOWNLOAD_URL ?= https://dl.resurrectedremix.com/{device}/{build}/{filename}
ifneq ($(RR_MAINTAINER),)
PRODUCT_PRODUCT_PROPERTIES += \
    ro.rr.maintainer=$(RR_MAINTAINER)
endif
