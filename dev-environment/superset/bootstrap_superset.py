import os

from superset.app import create_app


def ensure_admin(app, db) -> None:
    sm = app.appbuilder.sm
    username = os.environ["SUPERSET_ADMIN_USERNAME"]
    user = sm.find_user(username=username)
    if user is not None:
        return

    admin_role = sm.find_role("Admin")
    sm.add_user(
        username,
        os.environ["SUPERSET_ADMIN_FIRSTNAME"],
        os.environ["SUPERSET_ADMIN_LASTNAME"],
        os.environ["SUPERSET_ADMIN_EMAIL"],
        admin_role,
        os.environ["SUPERSET_ADMIN_PASSWORD"],
    )
    db.session.commit()


def ensure_service_user(app, db) -> None:
    """Create a local Superset user for automated API access (e.g. config-adapter).

    The username is the Keycloak sub UUID of a service identity that has
    TENANT-scoped DATASET_PAYLOAD_READ in the AuthZ Repository.  When Superset
    sends X-Trino-User: <username> to Trino (impersonate_user=True), OPA resolves
    the UUID to a valid user context with data permissions and allows the query.
    """
    sm = app.appbuilder.sm
    username = os.environ.get("SUPERSET_SERVICE_USERNAME")
    password = os.environ.get("SUPERSET_SERVICE_PASSWORD")
    if not username or not password:
        return

    if sm.find_user(username=username) is not None:
        return

    admin_role = sm.find_role("Admin")
    sm.add_user(
        username,
        "Service",
        "Account",
        f"{username}@civitas.local",
        admin_role,
        password,
    )
    db.session.commit()


def main() -> None:
    app = create_app()
    with app.app_context():
        from superset import db

        ensure_admin(app, db)
        ensure_service_user(app, db)
        # The Superset Config Adapter owns the CORE Trino connection and the narrow
        # dataset-creator role. Keep only the one-time local user bootstrap here.


if __name__ == "__main__":
    main()
