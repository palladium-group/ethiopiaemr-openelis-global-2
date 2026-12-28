import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import PathologyCaseWorkflowRail from "./PathologyCaseWorkflowRail";
import messages from "../../languages/en.json";

jest.mock("../utils/Utils", () => ({
  getFromOpenElisServer: jest.fn(),
  postToOpenElisServerFullResponse: jest.fn(),
}));

const { postToOpenElisServerFullResponse } = require("../utils/Utils");

const renderRail = (info) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <PathologyCaseWorkflowRail
        pathologySampleId={7}
        pathologySampleInfo={info}
        onCaseUpdated={() => {}}
      />
    </IntlProvider>,
  );

describe("PathologyCaseWorkflowRail payment hold", () => {
  beforeEach(() => {
    jest.clearAllMocks();
  });

  test("shows the payment hold instead of Grossing while awaiting payment", () => {
    renderRail({
      status: "AWAITING_PAYMENT",
      paymentStatus: "PENDING",
      labNumber: "26-000123",
    });

    expect(
      screen.getByText("OpenMRS payment status: Pending"),
    ).toBeInTheDocument();
    expect(screen.queryByText("Macroscopic description")).toBeNull();
    expect(postToOpenElisServerFullResponse).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole("button", { name: "Check payment" }));
    expect(postToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/pathology/caseView/7/checkPayment",
      "{}",
      expect.any(Function),
    );
  });

  test("re-checks payment when a held case is opened", () => {
    renderRail({ status: "AWAITING_PAYMENT", labNumber: "26-000123" });

    expect(postToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/pathology/caseView/7/checkPayment",
      "{}",
      expect.any(Function),
    );
    expect(screen.getByText("Checking payment status…")).toBeInTheDocument();
  });

  test("shows no payment hold for a case in Grossing", () => {
    renderRail({ status: "GROSSING", labNumber: "26-000123" });

    expect(screen.queryByRole("button", { name: "Check payment" })).toBeNull();
    expect(postToOpenElisServerFullResponse).not.toHaveBeenCalled();
  });
});

describe("PathologyCaseWorkflowRail special stain billing", () => {
  const caseWith = (order) => ({
    status: "ADDITIONAL_REQUEST",
    labNumber: "26-000123",
    requests: [{ id: "PAS", value: "PAS", status: "OPENED" }],
    specialStainOrders: [{ id: 5, stainName: "PAS", status: "SENT", ...order }],
  });

  beforeEach(() => {
    jest.clearAllMocks();
  });

  test("holds an unpaid stain, re-checks payment and allows cancelling", () => {
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback({
        ok: false,
        json: () => Promise.resolve({ code: "NOT_PAID" }),
      }),
    );
    renderRail(caseWith({ paymentStatus: "PENDING" }));

    expect(postToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/pathology/caseView/7/specialStains/checkPayment",
      "{}",
      expect.any(Function),
    );
    expect(screen.getByText("PAS: payment Pending")).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Start special stain" }),
    ).toBeDisabled();

    fireEvent.click(screen.getByRole("button", { name: "Cancel stain" }));
    expect(postToOpenElisServerFullResponse).toHaveBeenLastCalledWith(
      "/rest/pathology/caseView/7/specialStains/5/cancel",
      "{}",
      expect.any(Function),
    );
  });

  test("shows why OpenMRS refused the order and offers to send it again", () => {
    renderRail(
      caseWith({ status: "FAILED", failureReason: "No payment method" }),
    );

    expect(
      screen.getByText("PAS: not billed in OpenMRS (No payment method)"),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Send again" })).toBeVisible();
  });

  test("a paid stain can start", () => {
    renderRail(caseWith({ paymentStatus: "PAID" }));

    expect(
      screen.getByRole("button", { name: "Start special stain" }),
    ).toBeEnabled();
    expect(screen.queryByRole("button", { name: "Cancel stain" })).toBeNull();
    expect(postToOpenElisServerFullResponse).not.toHaveBeenCalled();
  });
});
